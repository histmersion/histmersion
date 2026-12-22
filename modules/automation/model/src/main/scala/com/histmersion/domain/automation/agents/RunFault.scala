package com.histmersion
package domain.automation.agents

import domain.kernel.entity.Id
import domain.kernel.problem.{Outcome, Problem}

final case class RunFault(id: Id[RunFault]) extends Problem derives CanEqual:
  def outcome: Outcome = Outcome.Fault
