package com.histmersion
package server

import api.research.workflows.FilterAnswer
import domain.automation.agents.RunSelection
import domain.automation.agents.generation.Canonical
import domain.automation.approvals.{ApprovalService, DecisionPolicy}
import domain.automation.models.JsonAnswer
import domain.automation.worklists.QueueService
import domain.library.search.SearchService
import domain.library.sources.SourceService
import domain.research.articles.ArticleService
import domain.research.workflows.{FilterInferrer, InferFilter, ResearchStorage, UnfilteredArticles}
import operations.grant.Authorizer
import util.runtime.Live

import java.time.Clock

import scala.caps.SharedCapability

final class ResearchWorkflowsWiring(
    articles: ArticleService,
    sources: SourceService,
    search: SearchService,
    approvals: ApprovalService,
    proposals: ApprovalService.Proposals,
    settlement: ApprovalService.Effects,
    policy: Live[DecisionPolicy],
    queues: QueueService,
    authorizer: Authorizer,
    inputs: ResearchWorkflowsWiring.Inputs,
    selection: RunSelection,
    clock: Clock
) extends SharedCapability:
  def inferFilter: InferFilter =
    val codecs = ResearchStorage.inferFilter
    val owner = UnfilteredArticles(
      inputs.inferFilter,
      articles,
      sources,
      search,
      approvals,
      proposals,
      settlement,
      policy,
      queues,
      authorizer,
      clock
    )
    InferFilter(
      owner,
      FilterInferrer(
        owner,
        inputs.canonical,
        FilterInferrer.answer(JsonAnswer.of[FilterAnswer](FilterInferrer.shape)),
        codecs,
        inputs.inferFilter,
        FilterInferrer.Selection(selection)
      ),
      codecs
    )

object ResearchWorkflowsWiring:
  final case class Inputs(inferFilter: Live[InferFilter.Settings], canonical: Canonical)
