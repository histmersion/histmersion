package com.histmersion
package util.plugins.guard

import domain.kernel.problem.Problems
import plugin.api.{Plugin, Processes}
import util.plugins.Grants
import util.process.{Argument, Processes as Launcher, ProcessProblem, ProcessSession, Tool}

final class GrantedProcesses(grants: Grants, launcher: Launcher) extends Processes:
  def run(tool: Processes.Tool, arguments: Vector[Processes.Argument]): Either[Plugin.Failure, Processes.Ran] =
    grants.runs(tool) match
      case Grants.Lent.Withheld => Left(GrantedProcesses.ungranted)
      case Grants.Lent.Granted  =>
        launcher
          .session(Tool.lift.rewrapped(tool))(summon[ProcessSession].run(arguments.map(Argument.lift.rewrapped(_))))
          .left
          .map(GrantedProcesses.failure)
          .map(ran =>
            Processes.Ran(Processes.Ran.Exit.lift.rewrapped(ran.exit), Processes.Ran.Output.of(ran.output.toBytes))
          )

object GrantedProcesses:
  private def ungranted: Plugin.Failure = Plugin.Failure.Broken(Plugin.Failure.Breakage.Ungranted)

  private def failure(problems: Problems): Plugin.Failure =
    problems.head match
      case ProcessProblem.Unbounded(_)         => ungranted
      case ProcessProblem.OutputTooLarge(_, _) => Plugin.Failure.Broken(Plugin.Failure.Breakage.Garbled)
      case ProcessProblem.NotStarted(_, _) | ProcessProblem.TimedOut(_, _) => Plugin.Failure.Unreachable
      case _                                                               => Plugin.Failure.Unreachable
