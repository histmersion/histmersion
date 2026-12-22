package com.histmersion
package server

import api.research.workflows.{ArticlesAnswer, CompileAnswer, FilterAnswer, ReviewAnswer}
import domain.automation.agents.{ApprovalCheckpoint, JsonCheckpoint, OutputComparison, RunOptionsParser, RunSelection}
import domain.automation.agents.generation.Canonical
import domain.automation.approvals.{ApprovalService, DecisionPolicy}
import domain.automation.goals.{GoalRecordService, GoalService}
import domain.automation.models.JsonAnswer
import domain.automation.worklists.QueueService
import domain.library.citations.CitationService
import domain.library.search.SearchService
import domain.library.sources.SourceService
import domain.research.articles.review.LedgerService
import domain.research.articles.{
  ArticleService,
  CoverageService,
  CritiqueService,
  DraftService,
  FormattingService,
  WritingService
}
import domain.research.workflows.{
  AreaPlanner,
  ArticleCompiler,
  CompileArticle,
  CompiledArticles,
  FilterInferrer,
  InferFilter,
  PlannedAreas,
  ProposeArticles,
  ResearchStorage,
  ReviewArticle,
  ReviewComparison,
  ReviewedArticles,
  ReviewFixer,
  ReviewPanelist,
  ReviewRecords,
  ReviewWrites,
  UnfilteredArticles
}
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

  def reviewArticle(reviewing: ResearchWorkflowsWiring.Reviewing): ReviewArticle =
    val codecs = ResearchStorage.reviewArticle
    val records = ReviewRecords(sources, authorizer)
    val selected = FilterInferrer.Selection(selection)
    val writes = ReviewWrites(
      articles,
      reviewing.writing,
      reviewing.ledgers,
      approvals,
      proposals,
      settlement,
      policy,
      codecs,
      authorizer
    )
    ReviewArticle(
      ReviewedArticles(
        inputs.reviewArticle,
        RunOptionsParser,
        ReviewedArticles.Site(
          articles,
          sources,
          reviewing.ledgers,
          reviewing.coverage,
          reviewing.critiques,
          reviewing.drafts,
          reviewing.formatting,
          queues,
          authorizer
        ),
        writes,
        clock
      ),
      ReviewPanelist(
        inputs.canonical,
        ReviewPanelist.Answers(
          rules = JsonAnswer.of[ReviewAnswer.Rules](ReviewPanelist.shape[ReviewAnswer.Rules]),
          rulesRaw = JsonCheckpoint.of[ReviewAnswer.Rules],
          coldReader = JsonAnswer.of[ReviewAnswer.ColdReader](ReviewPanelist.shape[ReviewAnswer.ColdReader]),
          coldReaderRaw = JsonCheckpoint.of[ReviewAnswer.ColdReader],
          skeptic = JsonAnswer.of[ReviewAnswer.Skeptic](ReviewPanelist.shape[ReviewAnswer.Skeptic]),
          skepticRaw = JsonCheckpoint.of[ReviewAnswer.Skeptic],
          recheck = JsonAnswer.of[ReviewAnswer.Recheck](ReviewPanelist.shape[ReviewAnswer.Recheck]),
          recheckRaw = JsonCheckpoint.of[ReviewAnswer.Recheck]
        ),
        codecs,
        inputs.reviewArticle,
        selected,
        records
      ),
      ReviewFixer(
        inputs.canonical,
        JsonAnswer.of[ReviewAnswer.Fixer](ReviewPanelist.shape[ReviewAnswer.Fixer]),
        JsonCheckpoint.of[ReviewAnswer.Fixer],
        codecs,
        inputs.reviewArticle,
        selected,
        records,
        ReviewFixer.Site(articles, reviewing.drafts, reviewing.critiques, authorizer)
      ),
      codecs
    )

  def compileArticle(compiling: ResearchWorkflowsWiring.Compiling): CompileArticle =
    val codecs = ResearchStorage.compileArticle(ApprovalCheckpoint.codec)
    CompileArticle(
      CompiledArticles(
        inputs.compileArticle,
        RunOptionsParser,
        CompiledArticles.Site(
          articles,
          compiling.writing,
          search,
          compiling.citations,
          proposals,
          queues,
          compiling.goals,
          authorizer
        ),
        compiling.children,
        clock
      ),
      ArticleCompiler(
        inputs.canonical,
        ArticleCompiler.Answers(
          extract = JsonAnswer.of[CompileAnswer.Extract](ReviewPanelist.shape[CompileAnswer.Extract]),
          extractRaw = JsonCheckpoint.of[CompileAnswer.Extract],
          draft = JsonAnswer.of[CompileAnswer.Draft](ReviewPanelist.shape[CompileAnswer.Draft]),
          draftRaw = JsonCheckpoint.of[CompileAnswer.Draft]
        ),
        codecs,
        inputs.compileArticle,
        FilterInferrer.Selection(selection),
        RunOptionsParser,
        ArticleCompiler.Site(sources, compiling.drafts, authorizer)
      ),
      codecs
    )

  def proposeArticles(goals: GoalService, planned: ProposeArticles.Planned): ProposeArticles =
    val codecs = ResearchStorage.proposeArticles
    ProposeArticles(
      PlannedAreas(
        inputs.proposeArticles,
        PlannedAreas.Site(goals, articles, sources, search, approvals, proposals, queues, authorizer),
        planned,
        clock
      ),
      AreaPlanner(
        inputs.canonical,
        JsonAnswer.of[ArticlesAnswer.Plan](ReviewPanelist.shape[ArticlesAnswer.Plan]),
        JsonCheckpoint.of[ArticlesAnswer.Plan],
        codecs,
        inputs.proposeArticles,
        FilterInferrer.Selection(selection),
        RunOptionsParser,
        AreaPlanner.Site(articles, search, authorizer)
      ),
      codecs
    )

object ResearchWorkflowsWiring:
  def comparisons: Vector[OutputComparison] = Vector(ReviewComparison(ResearchStorage.reviewArticle))
  final case class Inputs(
      inferFilter: Live[InferFilter.Settings],
      reviewArticle: Live[ReviewArticle.Settings],
      compileArticle: Live[CompileArticle.Settings],
      proposeArticles: Live[ProposeArticles.Settings],
      canonical: Canonical
  )

  final case class Compiling(
      writing: WritingService,
      drafts: DraftService,
      citations: CitationService,
      goals: GoalRecordService,
      children: CompileArticle.Children
  )

  final case class Reviewing(
      writing: WritingService,
      ledgers: LedgerService,
      coverage: CoverageService,
      critiques: CritiqueService,
      drafts: DraftService,
      formatting: FormattingService
  )
