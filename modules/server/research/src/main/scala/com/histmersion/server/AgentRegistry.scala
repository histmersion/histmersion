package com.histmersion
package server

import domain.automation.agents.{AgentDefinition, RunProgram, ToolName}
import domain.automation.workflows.{
  ApprovalEffect,
  Contributions,
  Flow,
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
    managerKinds: Vector[ManagerKindDefinition] = Vector.empty,
    flows: Vector[Flow] = Vector.empty,
    sites: Vector[Flow.Sited] = Vector.empty
) extends SharedCapability:

  def contributions: Contributions[CapSet^{library}] =
    val registered = kinds.flatMap(_.items.map(item => Flow.End.Item(item.name))).toSet
    def present(end: Flow.End): Boolean = end match
      case Flow.End.Item(_)                                             => registered.contains(end)
      case Flow.End.Decision(_) | Flow.End.List(_) | Flow.End.Scheduler => true
    val shown = flows.filter(flow => present(flow.from) && present(flow.to))
    val ends = shown.flatMap(flow => Vector(flow.from, flow.to)).toSet ++ registered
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
      effects = effects,
      flows = shown,
      sites = sites.filter(site => ends.contains(site.end))
    )

  def kinds: Vector[ManagerKindDefinition] =
    val registered = workflowDefinitions.map(_.id).toSet
    managerKinds.filter(_.items.forall(_.work match
      case ManagerKindDefinition.Work.Pipeline(workflow) => registered.contains(workflow)
      case ManagerKindDefinition.Work.Runless            => true))

  def offered: Vector[ToolName] = contributions.tools.map(_.name)
