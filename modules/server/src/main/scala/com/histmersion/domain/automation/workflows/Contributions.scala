package com.histmersion
package domain.automation.workflows

import com.histmersion.domain.automation.goals.ObjectiveProgress
import com.histmersion.domain.automation.managers.ManagerKindDefinition

final case class Contributions(
    workflows: List[WorkflowDefinition],
    tools: List[ToolContribution],
    managerKinds: List[ManagerKindDefinition],
    objectives: List[ObjectiveProgress]
)
