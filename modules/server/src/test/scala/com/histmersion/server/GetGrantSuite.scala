package com.histmersion
package server

import api.kernel.operation.Command
import api.kernel.problem.Error
import kernel.boundary.text.Show.shown
import util.runtime.Scope
import util.settings.Access

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import munit.FunSuite
import sttp.client4.{basicRequest, DefaultSyncBackend}
import sttp.model.{Method, Uri}
import sttp.tapir.server.netty.sync.NettySyncServer

import scala.util.Try

final class GetGrantSuite extends FunSuite:
  private def path(command: Command): String =
    command.path
      .map(segment =>
        segment.role match
          case Command.Segment.Role.Fixed   => segment.text.shown
          case Command.Segment.Role.Capture => "0"
      )
      .mkString("/", "/", "")

  private def refusedGrant(status: Int, body: String): Boolean =
    status >= 400 && Try(readFromString[Error](body)).toOption.exists(
      _.problems.exists(problem =>
        (problem.group.shown, problem.`case`.shown) match
          case ("grant", "NotPermitted") | ("access", "KeyRequired") => true
          case _                                                     => false
      )
    )

  private def undecoded(status: Int, body: String): Boolean =
    status == 400 && Try(readFromString[Error](body)).toOption.exists(_.problems.forall(_.group.shown == "request"))

  test(
    "a principal holding every read permission and nothing else is refused no GET: no GET handler lends a write grant"
  ):
    val loopback = Access.Written("127.0.0.0/8").network.getOrElse(fail("no network"))
    val composition =
      TestComposition(LibraryOracleServer.bundled, Vector(loopback), TestComposition.everyReader).composition
    val gets = composition.references.map(_.command).filter(_.method == Command.Method.Get)
    assert(gets.nonEmpty)
    val server = NettySyncServer(composition.options)
      .host("127.0.0.1")
      .port(0)
      .addEndpoints(composition.served.toList)
    val answered = Scope.supervisedWith(composition) {
      val binding = summon[Scope].lendingWith(composition)(server.start())
      val client = DefaultSyncBackend()
      try
        gets.map { command =>
          val response = basicRequest
            .method(Method.GET, Uri.unsafeParse(s"http://127.0.0.1:${binding.port}${path(command)}"))
            .send(client)
          (command, response.code.code, response.body.merge)
        }
      finally client.close()
    }
    assertEquals(
      answered.collect {
        case (command, status, body) if refusedGrant(status, body) => s"${path(command)}: $status $body"
      },
      Vector.empty
    )
    assert(
      answered.count((_, status, body) => !undecoded(status, body)) > gets.size / 2,
      answered.collect { case (command, status, body) if undecoded(status, body) => path(command) }.mkString(", ")
    )
