package com.histmersion
package domain.automation.autopilot

import domain.automation.agents.Engine
import domain.kernel.problem.Problems

final class AutopilotDrain(autopilot: AutopilotService) extends Engine.Drain:
  def standing: Either[Problems, Engine.Drain.Standing] =
    autopilot.current.map(AutopilotDrain.of)

object AutopilotDrain:
  def of(record: AutopilotService.Record): Engine.Drain.Standing =
    record.drainage match
      case AutoDecisions.Drainage.Working                                   => Engine.Drain.Standing.Working
      case AutoDecisions.Drainage.Draining | AutoDecisions.Drainage.Drained => Engine.Drain.Standing.Draining
