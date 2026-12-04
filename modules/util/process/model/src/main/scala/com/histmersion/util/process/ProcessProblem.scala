package com.histmersion.util.process

import com.histmersion.domain.kernel.problem.{Fault, Outcome, Problem}

enum ProcessProblem extends Problem derives CanEqual:
  case NotStarted(tool: Tool, fault: Fault)
  case Failed(tool: Tool, fault: Fault)

  def outcome: Outcome = this match
    case NotStarted(_, _) => Outcome.Unavailable
    case Failed(_, _)     => Outcome.Fault
