package com.histmersion.domain.library.canary

import com.histmersion.domain.kernel.problem.{Outcome, Problem}

enum ImportProblem extends Problem:
  case Unreadable(reason: String)

  def outcome: Outcome = Outcome.Usage
