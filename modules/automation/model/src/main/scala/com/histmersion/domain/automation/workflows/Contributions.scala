package com.histmersion
package domain.automation.workflows

import domain.automation.agents.{AgentDefinition, Tool}

final case class Contributions(
    workflows: Vector[WorkflowDefinition],
    tools: Vector[Tool.Contribution],
    definitions: Vector[AgentDefinition[?]],
    managerKinds: Vector[ManagerKindDefinition],
    objectives: Vector[ObjectiveProgress],
    effects: Vector[ApprovalEffect]
)
