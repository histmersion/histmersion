package com.histmersion
package server

import api.kernel.operation.{Command, Operation}
import domain.kernel.problem.Fault
import util.database.DatabaseProblem
import util.runtime.Scope
import util.settings.Access

import munit.FunSuite
import scribe.{Level, Logger, LogRecord}
import scribe.handler.LogHandler
import sttp.client4.{basicRequest, DefaultSyncBackend, UriContext}
import sttp.tapir.server.netty.sync.NettySyncServer

import java.util.concurrent.atomic.AtomicReference

final class ServerLogSuite extends FunSuite:
  private val reference = "histmersion { server { port = 8000 } }"

  private def loopback: Access.Network = Access.Written("127.0.0.0/8").network.getOrElse(fail("no network"))

  test("every answer names its trace; the log then shows the request under that trace, with its route and label"):
    val composition = TestComposition(reference, Vector(loopback), TestComposition.owner).composition
    val options = composition.options
    val served = composition.served.toList
    val (trace, version, missing, logged) = Scope.supervisedWith(composition) {
      val binding =
        summon[Scope].lending(NettySyncServer(options).host("127.0.0.1").port(0).addEndpoints(served).start())
      val backend = DefaultSyncBackend()
      try
        val asked = basicRequest
          .get(uri"http://127.0.0.1:${binding.port}/api/version")
          .header(ServerLog.labelHeader, "session-7")
          .send(backend)
        val notFound = basicRequest.get(uri"http://127.0.0.1:${binding.port}/api/problems/never-raised").send(backend)
        composition.log.writer.round()
        val traced = asked.header(ServerLog.traceHeader).getOrElse("")
        val log = basicRequest
          .get(uri"http://127.0.0.1:${binding.port}/api/log?trace=$traced")
          .send(backend)
        (traced, asked.code.code, notFound.code.code, log.body.fold(identity, identity))
      finally backend.close()
    }
    assertEquals(version, 200)
    assert(trace.matches("[0-9a-f]{8}-[0-9a-f]{4}-7[0-9a-f]{3}-[0-9a-f]{4}-[0-9a-f]{12}"), trace)
    assertEquals(missing, 404)
    assert(logged.contains(""""RequestAnswered":{"operation":"/api/version","method":"GET","status":200"""), logged)
    assert(logged.contains(""""label":"session-7""""), logged)
    assert(logged.contains(s""""trace":"$trace""""), logged)
    assert(logged.contains(""""client":"127.0.0.1""""), logged)

  test("a counted read is tallied, never recorded one by one; a problem answered is recorded in its trace"):
    val composition = TestComposition(reference, Vector(loopback), TestComposition.owner).composition
    val options = composition.options
    val served = composition.served.toList
    val logged = Scope.supervisedWith(composition) {
      val binding =
        summon[Scope].lending(NettySyncServer(options).host("127.0.0.1").port(0).addEndpoints(served).start())
      val backend = DefaultSyncBackend()
      try
        val _ = basicRequest.get(uri"http://127.0.0.1:${binding.port}/api/health").send(backend)
        val _ = basicRequest.get(uri"http://127.0.0.1:${binding.port}/api/problems/never-raised").send(backend)
        composition.log.writer.round()
        basicRequest
          .get(uri"http://127.0.0.1:${binding.port}/api/log")
          .send(backend)
          .body
          .fold(identity, identity)
      finally backend.close()
    }
    assert(!logged.contains(""""operation":"/api/health""""), logged)
    assert(logged.contains(""""ProblemRaised":{"id":null,"problem":"log.Unrecorded"}"""), logged)

  private def logged[A](work: => A): (A, Vector[String]) =
    val written = AtomicReference(Vector.empty[String])
    val handler = LogHandler(Level.Error) { (record: LogRecord) =>
      val _ = written.updateAndGet(_ :+ record.logOutput.plainText)
      ()
    }
    val _ = Logger.root.withHandler(handler).replace()
    val result =
      try work
      finally
        val _ = Logger.root.withoutHandler(handler).replace()
    (result, written.get())

  test("a problem answered as unclassified is logged with its cause and the stack it was met at"):
    val (answered, written) = logged(
      TestComposition.log
        .answers(ServerAnswers())
        .wire(
          Fault(
            Fault.Failure("java.lang.IllegalStateException"),
            Some(Fault.Detail("stale page")),
            Fault.Trace("java.lang.IllegalStateException: stale page\n\tat com.histmersion.Where.met(Where.scala:7)")
          )
        )
    )
    assertEquals(answered.`case`, ServerAnswers.unclassified.`case`)
    val line = written.find(_.contains("server.Unclassified")).getOrElse(fail(written.mkString("\n")))
    assert(line.contains("java.lang.IllegalStateException"), line)
    assert(line.contains("stale page"), line)
    assert(line.contains("at com.histmersion.Where.met(Where.scala:7)"), line)

  test("a problem the server has words for is answered without an error log"):
    val (answered, written) = logged(TestComposition.log.answers(ServerAnswers()).wire(DatabaseProblem.Fenced))
    assertNotEquals(answered.`case`, ServerAnswers.unclassified.`case`)
    assert(!written.exists(_.contains("Fenced")), written.mkString("\n"))

  test("the MCP log tool and the log commands are offered"):
    val composition = TestComposition(reference, Vector(loopback), TestComposition.owner).composition
    val names = composition.tools.map(_.name)
    assert(names.contains(Operation.Id("log")), names.toString)
    assert(!names.contains(Operation.Id("log_problem")), names.toString)
    val words = composition.listing.commands.map(_.words)
    assert(words.contains(Vector(Command.Word("log"))), words.toString)
    assert(words.contains(Vector(Command.Word("log"), Command.Word("problem"))), words.toString)
