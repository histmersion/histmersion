package com.histmersion
package server

import domain.automation.agents.{AgentDefinition, RunProgram, ToolName}
import domain.automation.workflows.{
  ApprovalEffect,
  Contributions,
  ManagerKindDefinition,
  ObjectiveProgress,
  WorkflowDefinition
}
import domain.library.agents.LibraryAgentTools
import domain.research.agents.ResearchAgentTools

import scala.caps.{CapSet, SharedCapability}

final class AgentRegistry(
    library: LibraryAgentTools^,
    research: ResearchAgentTools,
    effects: Vector[ApprovalEffect],
    workflowDefinitions: Vector[WorkflowDefinition] = Vector.empty,
    val programs: Vector[RunProgram] = Vector.empty,
    objectives: Vector[ObjectiveProgress] = Vector.empty,
    managerKinds: Vector[ManagerKindDefinition] = Vector.empty
) extends SharedCapability:

  def contributions: Contributions[CapSet^{library}] =
    Contributions(
      workflows = workflowDefinitions,
      tools = Vector(
        library.getSource,
        library.passages,
        library.searched,
        library.facets,
        library.neighbors,
        library.queried,
        research.article,
        library.followups,
        research.checkEdits,
        research.articleCoverage
      ),
      definitions = AgentDefinition.bundled,
      managerKinds = managerKinds,
      objectives = objectives,
      effects = effects
    )

  def offered: Vector[ToolName] = contributions.tools.map(_.name)
