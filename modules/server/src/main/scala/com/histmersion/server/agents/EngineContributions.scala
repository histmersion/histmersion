package com.histmersion
package server.agents

import com.histmersion.domain.library.workflows.AcquisitionWork
import com.histmersion.domain.library.workflows.EnrichManagerKind
import com.histmersion.domain.library.workflows.LibraryWorkflows
import com.histmersion.domain.library.workflows.WatchManagerKind
import com.histmersion.domain.research.workflows.ResearchWorkflows

import com.histmersion.domain.automation.agents.AgentRoster
import com.histmersion.domain.automation.agents.AgentsControllers
import com.histmersion.domain.automation.goals.PlanGoalPipeline
import com.histmersion.domain.automation.managers.HintEffectPipeline
import com.histmersion.domain.automation.workflows.PipelineDef
import com.histmersion.domain.automation.workflows.WorkflowDefinition

import com.histmersion.api.automation.Agents.Pipeline
import com.histmersion.api.automation.AgentRole
import com.histmersion.domain.automation.workflows.Contributions
import com.histmersion.server.{Deps, ServerWiring}
import com.histmersion.server.views.AutopilotView
import com.histmersion.lint.{movesTo, FeaturePlace}
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.G9Prefix, "pending G9 (namespaces, not prefixes)")
@movesTo(FeaturePlace.Server)
object EngineContributions:
  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def of(deps: Deps, w: ServerWiring, a: AgentsControllers): Contributions =
    def cfg = deps.cfg.agents
    val ds = deps.ds
    val library = LibraryWorkflows(() => deps.cfg, ds, deps.transactor, w.librarySite, a)
    val research = ResearchWorkflows(() => deps.cfg, w.researchSite, a, library.proposals)
    def engine(impl: PipelineDef): WorkflowDefinition = PipelineWorkflow.of(impl, a.definitions)
    val workflows: List[WorkflowDefinition] = List(
      library.enrichSource,
      research.reviewArticle,
      engine(PlanGoalPipeline(a.host, deps.queues, deps.workLists, a.goals, ds, cfg)),
      research.compileArticle,
      library.currencyCheck,
      library.acquisitionSweep,
      research.inferFilter,
      research.proposeArticles,
      engine(HintEffectPipeline(deps.workLists, a.approvalStore, ds, cfg))
    )
    Contributions(
      workflows,
      ToolboxOrder.ordered(library.tools ++ research.tools),
      List(research.reviewKind, library.enrichKind, research.seedKind, library.watchKind),
      List(research.objectives)
    )

  val roster: AgentRoster =
    AgentRoster(
      ToolboxOrder.names,
      io.scalaland.chimney.Transformer
        .derive[List[AgentRole], List[domain.automation.AgentRole]]
        .transform((Pipeline.values.toList.flatMap(_.roles) :+ AgentRole.Probe).distinct)
    )

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def enrich(a: AgentsControllers): EnrichManagerKind =
    a.workflows.managerKinds
      .collectFirst { case e: EnrichManagerKind => e }
      .getOrElse(throw IllegalStateException("no enrich manager kind is registered"))

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def work(a: AgentsControllers): AcquisitionWork = watch(a).work

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def watch(a: AgentsControllers): WatchManagerKind =
    a.workflows.managerKinds
      .collectFirst { case w: WatchManagerKind => w }
      .getOrElse(throw IllegalStateException("no watch manager kind is registered"))

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def autopilot(a: AgentsControllers): AutopilotView =
    AutopilotView(a.managing, watch(a).upstreams, work(a).acquireRecheck.status, a.clock)
