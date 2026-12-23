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
      managerKinds = kinds,
      objectives = objectives,
      effects = effects
    )

  def kinds: Vector[ManagerKindDefinition] =
    val registered = workflowDefinitions.map(_.id).toSet
    managerKinds.filter(_.items.forall(_.work match
      case ManagerKindDefinition.Work.Pipeline(workflow) => registered.contains(workflow)
      case ManagerKindDefinition.Work.Runless            => true))

  def offered: Vector[ToolName] = contributions.tools.map(_.name)
