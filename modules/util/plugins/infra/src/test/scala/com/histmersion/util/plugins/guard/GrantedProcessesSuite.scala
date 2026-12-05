package com.histmersion.util.plugins.guard

import com.histmersion.plugin.api.{Files, Plugin, Processes}
import com.histmersion.util.http.Url
import com.histmersion.util.nonempty.NonEmptyVector
import com.histmersion.util.plugins.Grants
import com.histmersion.util.process.{Argument, ExitCode, Processes as Launcher, ProcessProblem, Ran, Run, Tool}
import com.histmersion.util.storage.Content
import java.util.concurrent.atomic.{AtomicInteger, AtomicReference}
import munit.FunSuite

final class GrantedProcessesSuite extends FunSuite:
  private val grants =
    Grants(Vector.empty[Url.Host], Vector.empty[Files.Root], Vector(Processes.Tool("zqdb")), Vector.empty)

  test("a granted tool runs with its arguments; a non-zero exit is an answer"):
    val ran = AtomicReference(Vector.empty[(Tool, Vector[Argument])])
    val launcher = Launcher.scripted { (tool, arguments) =>
      val _ = ran.updateAndGet(_ :+ (tool -> arguments))
      Right(Ran(ExitCode(3), Content.utf8("zq out")))
    }
    val answer = GrantedProcesses(grants, launcher).run(Processes.Tool("zqdb"), Vector(Processes.Argument("list")))
    assertEquals(answer.map(_.exit), Right(Processes.Ran.Exit(3)))
    assertEquals(answer.map(_.output.plain.toVector), Right("zq out".getBytes("UTF-8").toVector))
    assertEquals(ran.get(), Vector(Tool("zqdb") -> Vector(Argument("list"))))

  test("a tool the manifest does not name is Ungranted and never runs; the launcher's problems map to failures"):
    val ran = AtomicInteger(0)
    val never = Launcher.scripted { (_, _) =>
      val _ = ran.incrementAndGet()
      Right(Ran(ExitCode(0), Content.utf8("")))
    }
    assertEquals(
      GrantedProcesses(grants, never).run(Processes.Tool("sh"), Vector.empty),
      Left(Plugin.Failure.Broken(Plugin.Failure.Breakage.Ungranted))
    )
    assertEquals(ran.get(), 0)
    def failing(problem: ProcessProblem): Either[Plugin.Failure, Processes.Ran] =
      GrantedProcesses(grants, Launcher.scripted((_, _) => Left(NonEmptyVector.one(problem))))
        .run(Processes.Tool("zqdb"), Vector.empty)
    assertEquals(failing(ProcessProblem.TimedOut(Tool("zqdb"), Run.Time(1000L))), Left(Plugin.Failure.Unreachable))
    assertEquals(
      failing(ProcessProblem.Unbounded(Tool("zqdb"))),
      Left(Plugin.Failure.Broken(Plugin.Failure.Breakage.Ungranted))
    )
    assertEquals(
      failing(ProcessProblem.OutputTooLarge(Tool("zqdb"), Run.Output(10))),
      Left(Plugin.Failure.Broken(Plugin.Failure.Breakage.Garbled))
    )
