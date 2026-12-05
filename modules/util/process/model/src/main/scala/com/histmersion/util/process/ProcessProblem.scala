package com.histmersion.util.process

import com.histmersion.domain.kernel.problem.{Fault, Outcome, Problem}

enum ProcessProblem extends Problem derives CanEqual:
  case NotStarted(tool: Tool, fault: Fault)
  case Failed(tool: Tool, fault: Fault)
  case TimedOut(tool: Tool, time: Run.Time)
  case OutputTooLarge(tool: Tool, output: Run.Output)
  case Unbounded(tool: Tool)

  def outcome: Outcome = this match
    case NotStarted(_, _)     => Outcome.Unavailable
    case Failed(_, _)         => Outcome.Fault
    case TimedOut(_, _)       => Outcome.Unavailable
    case OutputTooLarge(_, _) => Outcome.Fault
    case Unbounded(_)         => Outcome.Fault
