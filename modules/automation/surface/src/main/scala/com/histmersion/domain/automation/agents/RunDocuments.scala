package com.histmersion
package domain.automation.agents

import api.automation.agents.AgentState as WireAgentState
import domain.kernel.problem.{Outcome, Problem, Problems}
import util.jobs.RunJobs
import util.nonempty.NonEmptyVector
import util.runtime.Live

final class RunDocuments(limits: Live[RunService.DocumentLimits]) extends RunService.Documents:
  def canonical(document: RunJobs.Document): Either[Problems, RunJobs.Document] =
    val settings = limits.current
    AgentStateControllers
      .document(
        WireAgentState.Value.lift.carried(document),
        settings.scratch,
        Some(settings)
      )
      .map(RunJobs.Document.lift.carried(_))
      .left
      .map(_ => NonEmptyVector.one(RunDocuments.Refused.NotStorable))

object RunDocuments:
  enum Refused extends Problem derives CanEqual:
    case NotStorable
    def outcome: Outcome = Outcome.Refused
