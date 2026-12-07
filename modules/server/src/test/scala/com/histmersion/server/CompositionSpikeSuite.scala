package com.histmersion.server

import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.util.http.{Client, Http, Request, Response, Url}
import com.histmersion.util.process.{Argument, ExitCode, Processes, ProcessSession, Ran, Tool}
import com.histmersion.util.storage.{Content, Files, Key, Location}
import hearth.kindlings.di.DI
import munit.FunSuite
import scala.caps.SharedCapability

final class CompositionSpikeSuite extends FunSuite:
  import CompositionSpikeSuite.*

  private val client = Client(
    Client.Agent("spike"),
    Client.Seconds(1L),
    Client.Seconds(1L),
    Client.Streaming(Client.ChunkBytes(65536), Client.HeadBytes(65536L))
  )

  private def processes: Processes = Processes.scripted((_, _) => Right(Ran(ExitCode.Success, Content.utf8("ran"))))

  test("wire builds a composition's graph over lent capabilities, inside the block that lends them"):
    val answered =
      Http.open(client)(new Composition(Files.inMemory(Location.Scratch), processes, summon[Http]).shell.round())
    assertEquals(answered, Right("ran"))

  test("autowire builds the same graph from the capabilities passed to it"):
    val answered = Http.open(client)(
      DI.autowire[Shell](summon[Http], Files.inMemory(Location.Scratch), processes).round()
    )
    assertEquals(answered, Right("ran"))

object CompositionSpikeSuite:
  final class Notes(files: Files) extends SharedCapability:
    def keep(content: Content): Either[Problems, Unit] = files.write(Key("note"), content)
    def read: Either[Problems, Content] = files.read(Key("note"))

  final class Runner(processes: Processes) extends SharedCapability:
    def run: Either[Problems, Ran] = processes.session(Tool("true"))(summon[ProcessSession].run(Vector(Argument("x"))))

  final class Composition(val files: Files, val processes: Processes, val http: Http) extends SharedCapability:
    lazy val notes: Notes = DI.wire[Notes]
    lazy val runner: Runner = DI.wire[Runner]
    lazy val shell: Shell = DI.wire[Shell]

  final class Shell(notes: Notes, runner: Runner, http: Http) extends SharedCapability:
    def round(): Either[Problems, String] =
      for
        ran <- runner.run
        _ <- notes.keep(ran.output)
        kept <- notes.read
      yield kept.text

    def reach(url: Url): Either[Problems, Response] = http.send(Request.get(url))
