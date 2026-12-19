package com.histmersion
package util.plugins.guard

import domain.kernel.problem.Problems
import plugin.api.{AiFailure, AiRun, Plugin, Settings}
import util.plugins.Grants
import util.process.{Argument, ExitCode, Processes, Ran, Run, Tool}
import util.storage.{Content, Files, Location, Root}

import munit.FunSuite

import java.util.concurrent.atomic.AtomicReference

final class GrantedAiRunSuite extends FunSuite:
  private val command = Settings.Key("agents.providers.zq.command")

  private val granted = Grants(Vector.empty, Vector.empty, Vector.empty, Vector.empty, commands = Vector(command))

  private def settings(program: String): Settings = new Settings:
    def text(key: Settings.Key) = Right(Option.when(key == command)(Settings.Text.of(program)))
    def texts(key: Settings.Key) = Right(Vector.empty)
    def number(key: Settings.Key) = Right(None)
    def flag(key: Settings.Key) = Right(None)
    def credential(key: Settings.Key) = Right(None)
    def entries(key: Settings.Key) = Right(Vector.empty)

  private def bounds: GrantedAiRun.Bounds =
    GrantedAiRun.Bounds(Run.Output(65536), Run.Output(4000), Run.Grace(500L), Run.Grace(500L))

  private def launch(arguments: Vector[AiRun.Argument]): AiRun.Launch =
    AiRun.Launch(command, arguments, Vector.empty, AiRun.Launch.Input(""), Plugin.Failure.Seconds(5L))

  private def lent[A](grants: Grants, program: String, seen: AtomicReference[Vector[(Tool, Vector[Argument])]])(
      use: AiRun^ => A
  ): Either[Problems, A] =
    val processes = Processes.scripted { (tool, arguments) =>
      val _ = seen.updateAndGet(_ :+ (tool -> arguments))
      Right(Ran(ExitCode.Success, Content.utf8("answered\n")))
    }
    GrantedAiRun.lent(
      grants,
      settings(program),
      processes,
      Files.inMemory(Location.AgentHomes),
      Root("/home/zq"),
      bounds
    )(
      use
    )

  test("a command the grant does not list starts nothing"):
    val seen = AtomicReference(Vector.empty[(Tool, Vector[Argument])])
    assertEquals(
      lent(Grants.none, "zq", seen)(_.launch(launch(Vector.empty))),
      Right(Left(AiFailure.UngrantedCommand(command)))
    )
    assertEquals(seen.get(), Vector.empty)

  test("an unset command starts nothing"):
    val seen = AtomicReference(Vector.empty[(Tool, Vector[Argument])])
    assertEquals(lent(granted, " ", seen)(_.launch(launch(Vector.empty))), Right(Left(AiFailure.Unset(command))))
    assertEquals(seen.get(), Vector.empty)

  test("the granted program runs with its paths rendered by the host, and its lines come back"):
    val seen = AtomicReference(Vector.empty[(Tool, Vector[Argument])])
    val ran = lent(granted, "/opt/zq/bin/zq", seen) { run =>
      for
        _ <- run.write(AiRun.File("mcp.json"), AiRun.Content("{}"))
        read <- run.read(AiRun.File("mcp.json"))
        ran <- run.launch(
          launch(
            Vector(
              AiRun.Argument.Text(AiRun.Argument.Value("-p")),
              AiRun.Argument.At(AiRun.Path.Scratch(AiRun.File("mcp.json")))
            )
          )
        )
      yield (read, ran)
    }
    assertEquals(ran.map(_.map(_._1)), Right(Right(AiRun.Content("{}"))))
    assertEquals(ran.map(_.map(_._2.lines)), Right(Right(Vector(AiRun.Ran.Line("answered")))))
    val (tool, arguments) = seen.get().head
    assertEquals(tool, Tool("/opt/zq/bin/zq"))
    assertEquals(arguments.head, Argument("-p"))
    assert(arguments(1) != Argument("mcp.json"), arguments)

  test("a scratch file is one name below the step's folder"):
    val seen = AtomicReference(Vector.empty[(Tool, Vector[Argument])])
    assert(lent(granted, "zq", seen)(_.write(AiRun.File("../escape"), AiRun.Content("x"))).exists(_.isLeft))
    assert(lent(granted, "zq", seen)(_.write(AiRun.File("a/b"), AiRun.Content("x"))).exists(_.isLeft))
