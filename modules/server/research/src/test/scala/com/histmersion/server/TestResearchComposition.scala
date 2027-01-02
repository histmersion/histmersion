package com.histmersion
package server

import config.research.ResearchConfig
import config.settings.{LayeredSettings, Layers}
import domain.automation.subjects.{SubjectService, SubjectState}
import domain.catalogue.maptiles.MapTileService
import domain.catalogue.places.CatalogueState
import domain.catalogue.places.refinement.Service as RefinementService
import domain.kernel.paging.Paging
import domain.library.LibraryState
import domain.library.acquisition.{
  Acquiring,
  AssessmentService,
  AttemptService,
  CandidateService,
  Fetching,
  Searching,
  UpstreamQuotaService,
  WorklistService
}
import domain.library.ingest.Ingest
import domain.library.search.Search
import domain.research.articles.{Article, ArticleService, ResearchState}
import domain.research.articles.review.LedgerService
import operations.registry.{Answers, Mcp}
import server.views.{ArticleMentioning, ArticleTitles}
import util.data.registry.Registry as DataRegistry
import util.data.storage.StorageReports
import util.database.{PhysicalStats, Schema, SharedMemory, SharedState}
import util.http.Http
import util.jobs.JobService
import util.plugins.{PluginSet, RelinkRecord}
import util.runtime.{Graph, Live}
import util.settings.{Access, Roles}

import java.time.Clock

object TestResearchComposition:
  def apply(
      reference: String,
      trusted: Vector[Access.Network],
      trustedAs: Roles.Name,
      answers: Answers = ResearchAnswers()
  ): ResearchComposition =
    Boot(reference, trusted, trustedAs, answers = answers).composition

  final case class Boot(
      reference: String,
      trusted: Vector[Access.Network],
      trustedAs: Roles.Name,
      articles: ArticleService = ArticleService.InMemory(SharedState(ResearchState.empty)),
      ledgers: LedgerService = LedgerService.InMemory(SharedState(ResearchState.empty)),
      subjects: SubjectService = SubjectService.InMemory(SharedState(SubjectState.empty)),
      articleFollower: Article.Rename.Follower = Article.Rename.Follower.none,
      keyed: TestUtilComposition.Keyed = TestUtilComposition.Keyed(Vector.empty, None),
      mcpLimits: Mcp.Limits = TestLibraryDefaults.mcpLimits,
      ingestItems: Ingest.Queue.Items = TestLibraryDefaults.noItems,
      contributed: AgentsComposition.Contributed = TestAgentsComposition.Contributed.none,
      plugins: Live[PluginSet] = Live.fixed(PluginSet.empty),
      relinkRecord: RelinkRecord = RelinkRecord.InMemory(None),
      jobService: Option[JobService] = None,
      dataRoots: Vector[StorageReports.Target] = Vector.empty,
      storageRegistry: Option[DataRegistry] = None,
      physicalStats: PhysicalStats = PhysicalStats.Fixed(
        Right(PhysicalStats.Database(PhysicalStats.Name("histmersion_memory"), Schema.Bytes(0L))),
        Right(Vector.empty)
      ),
      upstreams: Http = TestLibraryDefaults.offline,
      assessments: Option[AssessmentService] = None,
      siteTypes: RefinementService = RefinementService.InMemory(SharedState(CatalogueState.empty)),
      outbound: Http = TestLibraryDefaults.offline,
      fetching: Fetching = TestLibraryDefaults.noCopies,
      acquirePolicy: Acquiring.Policy = TestLibraryDefaults.legalOnly,
      acquireItems: Option[WorklistService] = None,
      acquireAttempts: Option[AttemptService] = None,
      candidateSearching: Searching = Searching.Known(Map.empty, Map.empty),
      candidateStore: Option[CandidateService] = None,
      quotaStore: Option[UpstreamQuotaService] = None,
      liveEvents: Option[Live[EventComponents]] = None,
      livePageSize: Option[Live[Paging.Size]] = None,
      runtimeGraph: Option[Graph[Layers, Http^{}]] = None,
      runtimeSettings: Option[LayeredSettings] = None,
      tileService: Option[MapTileService] = None,
      discovery: StorageReports.Discovery = StorageReports.Discovery.none,
      compositionClock: Clock = TestLibraryDefaults.clock,
      answers: Answers = ResearchAnswers()
  ):
    val part
        : TestLibraryComposition.Boot^{contributed, relinkRecord, upstreams, outbound, fetching, candidateSearching} =
      TestLibraryComposition.Boot(
        reference,
        trusted,
        trustedAs,
        keyed = keyed,
        mcpLimits = mcpLimits,
        ingestItems = ingestItems,
        mentions = ArticleMentioning(articles),
        articleTitles = ArticleTitles(articles),
        subjects = subjects,
        contributed = contributed,
        plugins = plugins,
        relinkRecord = relinkRecord,
        jobService = jobService,
        dataRoots = dataRoots,
        storageRegistry = storageRegistry,
        physicalStats = physicalStats,
        upstreams = upstreams,
        assessments = assessments,
        siteTypes = siteTypes,
        outbound = outbound,
        fetching = fetching,
        acquirePolicy = acquirePolicy,
        acquireItems = acquireItems,
        acquireAttempts = acquireAttempts,
        candidateSearching = candidateSearching,
        candidateStore = candidateStore,
        quotaStore = quotaStore,
        liveEvents = liveEvents,
        livePageSize = livePageSize,
        runtimeGraph = runtimeGraph,
        runtimeSettings = runtimeSettings,
        tileService = tileService,
        discovery = discovery,
        compositionClock = compositionClock,
        answers = answers
      )
    val transactions: SharedMemory = part.transactions
    val library: SharedState[LibraryState] = part.library
    val catalogue: SharedState[CatalogueState] = part.catalogue

    def composition: ResearchComposition^ = over(part.composition)

    def over(below: LibraryComposition^): ResearchComposition^ =
      ResearchComposition(
        library = below,
        clock = TestLibraryDefaults.clock,
        mediaTransactions = part.transactions,
        articleFollower = articleFollower,
        articles = articles,
        ledgers = ledgers,
        research = ResearchConfig(
          coverageSources = Search.Selection.Most(1000),
          coverageReasonChars = Article.Rationale.Chars(500),
          articleVersions = Article.Version.Most(20),
          articleSummaryChars = Article.Summary.Chars(80)
        ),
        acquisitionClock = TestLibraryDefaults.clock
      )
