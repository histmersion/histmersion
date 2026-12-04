package com.histmersion.util.process

import com.histmersion.domain.kernel.problem.Problem

final class LaunchingProcessesSuite extends ProcessesContractSuite("launching"):
  def processes: Processes = Processes.launching

  test("a tool that does not exist is not started"):
    val ran = processes.session(Tool("histmersion-no-such-tool"))(summon[ProcessSession].run(Vector.empty))
    val problem: Option[Problem] = ran.left.toOption.map(_.head)
    assert(problem.exists {
      case ProcessProblem.NotStarted(tool, _) => tool == Tool("histmersion-no-such-tool")
      case _                                  => false
    })
