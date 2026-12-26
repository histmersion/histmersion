package com.histmersion
package util.process

import domain.kernel.problem.{Problem, Problems}
import util.nonempty.NonEmptyVector

final class LaunchingProcessesSuite extends ProcessesContractSuite("launching"):
  private def roomy: Run.Limits =
    Run.Limits(time = Run.Time(10000L), output = Run.Output(1000), grace = Run.Grace(1000L))

  def processes: Processes = Processes.launching(Map(Tool("sh") -> roomy, Tool("histmersion-no-such-tool") -> roomy))

  private def shell(script: Argument, limits: Run.Limits): Either[Problems, Ran] =
    Processes
      .launching(Map(Tool("sh") -> limits))
      .session(Tool("sh"))(summon[ProcessSession].run(Vector(Argument("-c"), script)))

  test("a tool that does not exist is not started"):
    val ran = processes.session(Tool("histmersion-no-such-tool"))(summon[ProcessSession].run(Vector.empty))
    val problem: Option[Problem] = ran.left.toOption.map(_.head)
    assert(problem.exists {
      case ProcessProblem.NotStarted(tool, _) => tool == Tool("histmersion-no-such-tool")
      case _                                  => false
    })

  test("a tool with no limits stated is not started"):
    assertEquals(
      Processes.launching(Map.empty).session(Tool("sh"))(summon[ProcessSession].run(Vector(Argument("-c")))),
      Left(NonEmptyVector.one(ProcessProblem.Unbounded(Tool("sh"))))
    )

  test("a tool still running past its time is stopped and answers TimedOut"):
    val short = Run.Limits(time = Run.Time(200L), output = Run.Output(1000), grace = Run.Grace(1000L))
    assertEquals(
      shell(Argument("printf started; exec sleep 30"), short),
      Left(NonEmptyVector.one(ProcessProblem.TimedOut(Tool("sh"), Run.Time(200L))))
    )

  test("a tool that ignores the request to stop is killed after the grace"):
    val short = Run.Limits(time = Run.Time(200L), output = Run.Output(1000), grace = Run.Grace(200L))
    assertEquals(
      shell(Argument("trap '' TERM; while :; do sleep 1; done"), short),
      Left(NonEmptyVector.one(ProcessProblem.TimedOut(Tool("sh"), Run.Time(200L))))
    )

  test("a tool writing more than its output limit is stopped and answers OutputTooLarge"):
    val small = Run.Limits(time = Run.Time(10000L), output = Run.Output(100), grace = Run.Grace(1000L))
    assertEquals(
      shell(Argument("yes"), small),
      Left(NonEmptyVector.one(ProcessProblem.OutputTooLarge(Tool("sh"), Run.Output(100))))
    )

  test("a tool exiting within its limits reports all its output, up to the limit itself"):
    val exact = Run.Limits(time = Run.Time(10000L), output = Run.Output(5), grace = Run.Grace(1000L))
    assertEquals(shell(Argument("printf 12345"), exact).map(_.output.text), Right("12345"))

  test("bounded commands receive an environment without putting credentials in arguments"):
    val result = processes.session(Tool("sh")) {
      summon[ProcessSession].run(
        Vector(Argument("-c"), Argument("printf '%s' \"$HISTMERSION_PROCESS_TEST\"")),
        Map(Service.Name("HISTMERSION_PROCESS_TEST") -> Service.Value("credential fixture"))
      )
    }
    assertEquals(result.map(_.output.text), Right("credential fixture"))

  test("a bounded command sees only the passed names of the server's environment and its own puts"):
    val wide = Run.Limits(time = Run.Time(10000L), output = Run.Output(100000), grace = Run.Grace(1000L))
    val result = Processes.launching(Map(Tool("sh") -> wide)).session(Tool("sh")) {
      summon[ProcessSession].run(
        Vector(Argument("-c"), Argument("env | cut -d= -f1 | sort -u")),
        Map(Service.Name("PROJ_DATA") -> Service.Value("/fixture/proj"))
      )
    }
    val shell = Set("PWD", "OLDPWD", "SHLVL", "_")
    val allowed = Service.Name.passed.map(_.text).toSet ++ shell + "PROJ_DATA"
    val seen = result.map(_.output.text.linesIterator.toVector).getOrElse(fail("the command did not run"))
    assert(seen.contains("PROJ_DATA"), seen.toString)
    assert(seen.forall(allowed.contains), seen.filterNot(allowed.contains).toString)

  test("diagnostic capture discards large stdout while retaining bounded stderr"):
    val small = Run.Limits(time = Run.Time(10000L), output = Run.Output(100), grace = Run.Grace(1000L))
    val scripted = Processes.launching(Map(Tool("sh") -> small))
    val arguments = Vector(Argument("-c"), Argument("printf '%0100000d' 0; printf diagnostic >&2"))
    val diagnostic = scripted.session(Tool("sh")) {
      summon[ProcessSession].run(arguments, Map.empty, Run.Capture.Diagnostics)
    }
    assertEquals(diagnostic.map(_.output.text), Right("diagnostic"))
    val combined = scripted.session(Tool("sh"))(summon[ProcessSession].run(arguments))
    assertEquals(combined.left.toOption.map(_.head), Some(ProcessProblem.OutputTooLarge(Tool("sh"), Run.Output(100))))

  test("diagnostic capture still enforces the stderr limit"):
    val small = Run.Limits(time = Run.Time(10000L), output = Run.Output(100), grace = Run.Grace(1000L))
    val result = Processes.launching(Map(Tool("sh") -> small)).session(Tool("sh")) {
      summon[ProcessSession].run(
        Vector(Argument("-c"), Argument("printf '%0100000d' 0 >&2")),
        Map.empty,
        Run.Capture.Diagnostics
      )
    }
    assertEquals(result.left.toOption.map(_.head), Some(ProcessProblem.OutputTooLarge(Tool("sh"), Run.Output(100))))
