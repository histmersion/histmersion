package com.histmersion
package server

import domain.automation.agents.{AgentDefinition, RunModels, RunToken, ToolName}
import domain.automation.agents.generation.AgentGeneration
import domain.automation.models.ModelStep
import kernel.Secret
import util.runtime.Live

final class RunWhole(generation: Live[AgentGeneration]) extends RunModels.Whole:
  def request(
      definition: AgentDefinition.Name,
      known: Vector[ToolName],
      offered: Vector[ToolName],
      token: Secret[RunToken.Text]
  ): ModelStep =
    val settings = generation.current
    ModelStep(
      role = Some(ModelStep.Role.lift.carried(definition)),
      known = known,
      builtins = Vector.empty,
      grant = Some(
        ModelStep.Grant(
          ModelStep.Server("histmersion"),
          ModelStep.Url.lift.carried(settings.agentMcp),
          token.map(ModelStep.Token.lift.carried(_))
        )
      ),
      quota = Some(ModelStep.Url.lift.carried(settings.quota))
    )
