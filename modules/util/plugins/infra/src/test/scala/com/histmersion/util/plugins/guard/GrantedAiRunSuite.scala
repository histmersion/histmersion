package com.histmersion
package util.plugins.guard

import domain.kernel.problem.Problems
import plugin.api.{AiFailure, AiRun, Plugin, Settings}
import util.plugins.Grants
import util.process.{Argument, ExitCode, Processes, Ran, Run, Tool}
import util.storage.{Content, Files, Location, Root}

import munit.FunSuite

import java.util.concurrent.atomic.{AtomicInteger, AtomicReference}

final class GrantedAiRunSuite extends FunSuite:
  private val command = Settings.Key("agents.providers.zq.command")

  private val granted = Grants(Vector.empty, Vector.empty, Vector.empty, Vector.empty, commands = Vector(command))

  private val homeKey = Settings.Key("agents.providers.zq.home")

  private def settings(program: String): Settings = new Settings:
    def text(key: Settings.Key) = Right(
      Option
        .when(key == command)(Settings.Text.of(program))
        .orElse(Option.when(key == homeKey)(Settings.Text("/zq/home")))
    )
    def texts(key: Settings.Key) = Right(Vector.empty)
    def number(key: Settings.Key) = Right(None)
    def flag(key: Settings.Key) = Right(None)
    def credential(key: Settings.Key) = Right(None)
    def entries(key: Settings.Key) = Right(Vector.empty)

  private def bounds: GrantedAiRun.Bounds =
    GrantedAiRun.Bounds(Run.Output(65536), Run.Output(4000), Run.Grace(500L), Run.Grace(500L), Vector.empty)

  private def launch(arguments: Vector[AiRun.Argument]): AiRun.Launch =
    AiRun.Launch(command, arguments, Vector.empty, AiRun.Launch.Input(""), Plugin.Failure.Seconds(5L))

  private def lent[A](
      grants: Grants,
      program: String,
      seen: AtomicReference[Vector[(Tool, Vector[Argument])]],
      homes: Vector[HeldHomes.Home] = Vector.empty,
      free: AtomicReference[Vector[Boolean]] = AtomicReference(Vector.empty)
  )(
      use: AiRun^ => A
  ): Either[Problems, A] =
    val processes = Processes.scripted { (tool, arguments) =>
      val _ = seen.updateAndGet(_ :+ (tool -> arguments))
      homes.foreach(home => free.updateAndGet(_ :+ home.exclusively(()).isDefined))
      Right(Ran(ExitCode.Success, Content.utf8("answered\n")))
    }
    GrantedAiRun.lent(
      grants,
      settings(program),
      processes,
      Files.inMemory(Location.AgentHomes),
      Root("/home/zq"),
      bounds,
      HeldHomes.of(homes)
    )(
      use
    )

  test("a launch whose paths fall in a held home holds the home's shared lock while it runs; others leave it free"):
    val seen = AtomicReference(Vector.empty[(Tool, Vector[Argument])])
    val home = HeldHomes.Home(Location.CodexSessions, Root("/zq/home"))
    val free = AtomicReference(Vector.empty[Boolean])
    val inside = launch(Vector(AiRun.Argument.At(AiRun.Path.Setting(homeKey))))
    val apart = launch(Vector(AiRun.Argument.At(AiRun.Path.Work)))
    val ran = lent(granted, "zq", seen, Vector(home), free)(run => (run.launch(inside), run.launch(apart)))
    assert(ran.exists((first, second) => first.isRight && second.isRight), ran)
    assertEquals(free.get(), Vector(false, true))
    assertEquals(home.exclusively("tidied"), Some("tidied"))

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

  test("the host reports model progress without changing the plugin run interface"):
    val beats = AtomicInteger()
    val processes = Processes.scripted((_, _) => Right(Ran(ExitCode.Success, Content.utf8("first\nsecond\n"))))
    val ran = GrantedAiRun.lent(
      granted,
      settings("zq"),
      processes,
      Files.inMemory(Location.AgentHomes),
      Root("/home/zq"),
      bounds,
      HeldHomes.of(Vector.empty),
      new GrantedAiRun.Progress:
        def beat(): Unit =
          val _ = beats.incrementAndGet()
    )(_.launch(launch(Vector.empty)))
    assert(ran.exists(_.isRight), ran)
    assertEquals(beats.get(), 2)
