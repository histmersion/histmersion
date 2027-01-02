package com.histmersion
package domain.automation.workflows

import domain.automation.agents.{AgentDefinition, AgentTool}

final case class Contributions[C^](
    workflows: Vector[WorkflowDefinition],
    tools: Vector[AgentTool.Contribution^{C}],
    definitions: Vector[AgentDefinition[?]],
    managerKinds: Vector[ManagerKindDefinition],
    objectives: Vector[ObjectiveProgress],
    effects: Vector[ApprovalEffect],
    housework: Vector[Housework] = Vector.empty,
    flows: Vector[Flow] = Vector.empty,
    sites: Vector[Flow.Sited] = Vector.empty
)
