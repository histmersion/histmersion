package com.histmersion
package server

import api.catalogue.periods.PeriodsOperations
import api.kernel.BuildId
import api.settings.instance.{About, Info}
import config.automation.{ApprovalConfig, FocusConfig, ManagersConfig, SchedulerConfig}
import config.catalogue.{EventsConfig, MapTilesConfig, PlacesConfig}
import config.data.{BundlesConfig, DataConfig, HistoryConfig, LintConfig, MergeConfig, StorageBudgetsConfig}
import config.library.{CandidateSweepConfig, DiscoveryConfig, IngestConfig, LibraryConfig}
import config.media.{
  CardConfig,
  IiifConfig,
  IllustrationConfig,
  ImportConfig,
  LicenceConfig,
  MediaConfig,
  OpenLibraryConfig
}
import config.plugins.PluginHostConfig
import config.research.ResearchConfig
import config.settings.{LayeredSettings, Layers, ReferenceConf, SystemRolesConfig, Ui}
import config.storage.StorageConfig
import domain.automation.activity.Timeline
import domain.automation.agents.{AgentStateService, RunSupervisor, RunTokens, Scratch, ToolResultCap}
import domain.automation.agents.generation.AgentGeneration
import domain.automation.approvals.{ApprovalService, StoredProposals}
import domain.automation.focus.FocusService
import domain.automation.goals.{GoalRecordService, GoalReferable, GoalService}
import domain.automation.managers.{ManagerService, ManagerState, ScheduleService}
import domain.automation.scheduler.SchedulerService
import domain.automation.subjects.{SubjectService, SubjectState}
import domain.automation.worklists.QueueService
import domain.catalogue.events.{
  CatalogueStanding,
  Event,
  EventImportService,
  EventJobs,
  EventsControllers,
  EventService,
  GeometryCodec
}
import domain.catalogue.evidence.{Attestation, AttestationService, EventLinkService, EventMatcher}
import domain.catalogue.evidence.passages.Passage
import domain.catalogue.gazetteer.{
  CatalogueJobs,
  FindingCheck,
  FindingCheckService,
  Gazetteer,
  GazetteerControllers,
  GazetteerService,
  Geocode,
  StorageGazetteerFiles
}
import domain.catalogue.maptiles.{MapTileService, MvtWriter}
import domain.catalogue.periods.{HistoricalPeriod, PeriodoDataset, PeriodService, PeriodsSources}
import domain.catalogue.places.PictureEquivalentsService
import domain.catalogue.places.PlaceScopeService
import domain.catalogue.places.{
  CatalogueState,
  FindingPlacements,
  FindingPlaces,
  PictureCatalogueService,
  PictureCategoryService,
  Place,
  PlaceCheckService,
  PlacesControllers,
  PlaceService
}
import domain.catalogue.places.refinement.Service as RefinementService
import domain.catalogue.places.stored.SiteTypeDecoder
import domain.kernel.contribution.PluginContribution
import domain.kernel.creator.Creator
import domain.kernel.database.WriteTx
import domain.kernel.entity.Id
import domain.kernel.entity.IdSource
import domain.kernel.grant.Granted
import domain.kernel.paging.Paging
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.kernel.time.Year
import domain.library.LibraryState
import domain.library.acquisition.{
  Acquiring,
  AssessmentService,
  Attempt,
  AttemptService,
  CandidateService,
  CoreQuota,
  Discovery,
  Fetching,
  Fulfilment,
  HttpScholarly,
  Recheck,
  Retraction,
  Scholarly,
  Searching,
  UpstreamQuotaService,
  Verdict,
  WorklistService
}
import domain.library.checks.{Check, CheckService as SourceChecks}
import domain.library.citations.{Articles, CitationService, Cited}
import domain.library.findings.FindingService
import domain.library.formatting.MarkdownParser
import domain.library.ingest.{ConversionService, Converter, Ingest, Originals, StoredOriginals, Worker}
import domain.library.notes.stored.NoteYaml
import domain.library.query.QueryService
import domain.library.search.{GoalLinks, Search, SearchService, SourcePlacesService}
import domain.library.sources.{
  AttestationSourceReferrer,
  Body,
  EventSourceReferrer,
  MediaReferrer,
  Passages,
  Source,
  SourceService
}
import domain.library.stored.StoredIngest
import domain.media.assets.DisplayService
import domain.media.assets.{
  AssetService,
  FigureHeader,
  IdentityService,
  NewFigure,
  PictureControllers,
  PictureService,
  ReadService,
  TargetFacts
}
import domain.media.assets.{CardService, LicenceCheck, MediaMapLayer, PictureMapProjection}
import domain.media.covers.{CoverCandidates, CoverFiles, CoverService, OpenLibraryService}
import domain.media.figures.{FigureService, IllustrationService}
import domain.media.imports.{ImportService, MediaStore}
import domain.media.links.{AssetLinkService, LinkAliases}
import domain.personal.{
  Bookmark,
  BookmarkService,
  Note,
  NoteService,
  Personal,
  ReadingService,
  ReadMark,
  Seen,
  SeenService,
  Target
}
import domain.research.articles.{Article, ArticleService, ResearchState}
import domain.research.articles.review.LedgerService
import kernel.Like
import kernel.Secret
import operations.grant.{Authorizer, Grant}
import operations.registry.Mcp
import plugin.api.UpstreamBudget
import server.views.{ArticleMentioning, ArticleReadable, ArticleReferable, ArticleTitles, PictureReferable}
import util.basemap.{
  Basemap,
  BasemapService,
  HttpBasemapFetch,
  PmTiles,
  RasterTerrainSampler,
  StorageBasemapStore,
  TerrainSampler
}
import util.data.backup.Restore
import util.data.backup.{Backup, BackupJobs, BackupService, StoredArchives}
import util.data.credits.Credits
import util.data.exchange.{
  BundleEncoding,
  BundleService,
  Carried,
  History,
  ImportedBundles,
  ImportHistory,
  ManifestEncoding,
  MergeApply,
  MergeHistory,
  MergePlanner,
  MergePlans,
  MergeRule,
  PlanRelabels,
  Report,
  Session,
  StoredBundles,
  StoredImports
}
import util.data.maintenance.{Maintenance, MaintenanceService, Permit}
import util.data.storage.{FileStorageReports, StorageReports}
import util.database.{PhysicalStats, Savepoints, Schema, SharedMemory, SharedState, SharedTransactor, Writes}
import util.http.Response
import util.http.{Http, HttpProblem, Url}
import util.identity.{Alias, IdentityExchange, Ids, Origin, OriginService, Record, RecordService, Referables, Reference}
import util.jobs.{Job, JobService, MergeApplyRuns}
import util.log.{JournalFiles, LogInbox, LogService, LogWriter, Query, Recording, Retention, Tracing}
import util.nonempty.NonEmptyVector
import util.ocr.ConverterSupervisor
import util.plugins.Grants
import util.plugins.PluginSet
import util.plugins.ProviderCalled
import util.plugins.RelinkRecord
import util.plugins.guard.Guarded
import util.runtime.{Graph, Live, Response as StreamResponse}
import util.settings.{Access, Reload, Restarter, Roles, SettingsFile}
import util.storage.{Content, Files, Key, Location, Root}
import util.storage.inspection.{Inspector, Measurement}

import org.ekrich.config.{Config, ConfigFactory}
import sttp.tapir.model.ServerRequest

import java.nio.charset.StandardCharsets.UTF_8
import java.time.{Clock, Duration, Instant, ZoneOffset}
import java.util.Random

final case class TestComposition(
    reference: String,
    trusted: Vector[Access.Network],
    trustedAs: Roles.Name,
    keyed: TestComposition.Keyed = TestComposition.Keyed(Vector.empty, None),
    mcpLimits: Mcp.Limits = TestComposition.mcpLimits,
    ingestItems: Ingest.Queue.Items = TestComposition.noItems,
    articles: ArticleService = ArticleService.InMemory(SharedState(ResearchState.empty)),
    ledgers: LedgerService = LedgerService.InMemory(SharedState(ResearchState.empty)),
    subjects: SubjectService = SubjectService.InMemory(SharedState(SubjectState.empty)),
    plugins: Live[PluginSet] = Live.fixed(PluginSet.empty),
    relinkRecord: RelinkRecord = RelinkRecord.InMemory(None),
    jobService: Option[JobService] = None,
    dataRoots: Vector[StorageReports.Target] = Vector.empty,
    physicalStats: PhysicalStats = PhysicalStats.Fixed(
      Right(PhysicalStats.Database(PhysicalStats.Name("histmersion_memory"), Schema.Bytes(0L))),
      Right(Vector.empty)
    ),
    upstreams: Http = TestComposition.offline,
    assessments: Option[AssessmentService] = None,
    siteTypes: RefinementService = RefinementService.InMemory(SharedState(CatalogueState.empty)),
    outbound: Http = TestComposition.offline,
    fetching: Fetching = TestComposition.noCopies,
    acquirePolicy: Acquiring.Policy = TestComposition.legalOnly,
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
    backupWiring: Option[BackupWiring^] = None,
    maintenanceWiring: Option[MaintenanceWiring^] = None,
    bundleWiring: Option[BundleWiring^] = None,
    discovery: StorageReports.Discovery = StorageReports.Discovery.none,
    compositionClock: Clock = TestComposition.clock
):
  val transactions: SharedMemory = SharedMemory()
  val library: SharedState[LibraryState] = transactions.cell(LibraryState.empty)
  val catalogue: SharedState[CatalogueState] = transactions.cell(CatalogueState.empty)
  val goalState: SharedState[GoalService.State] = transactions.cell(GoalService.State.empty)
  private val goalIdentity: IdentityExchange =
    IdentityExchange.InMemory(transactions.cell(IdentityExchange.State.empty))
  private val goalSite: Carried.Site =
    Carried.Site(TestComposition.clock, Ids(TestComposition.clock, Random(97)), TestComposition.origin)
  val searchGoals: Search.Goals = GoalLinks(GoalService.InMemory(goalState, goalIdentity, goalSite))
  val managers: ManagerService = ManagerService.InMemory(
    transactions.cell(ManagerState.empty),
    ManagerService.Goals.over(GoalService.InMemory(goalState, goalIdentity, goalSite)),
    TestComposition.clock
  )

  def composition: Composition^ = memory(TestComposition.noConverter)
  def composition(basemap: BasemapService, basemapSite: BasemapService.Site): Composition^ =
    memory(TestComposition.noConverter, basemap = basemap, basemapSite = basemapSite)

  def composition(periods: PeriodService, periodsSources: PeriodsSources): Composition^ =
    memory(TestComposition.noConverter, periods = periods, periodsSources = periodsSources)

  def composition(
      places: PlaceService,
      placesLimits: PlacesControllers.Limits,
      periods: PeriodService,
      periodsSources: PeriodsSources,
      basemap: BasemapService,
      basemapSite: BasemapService.Site
  ): Composition^ =
    composition(
      places,
      placesLimits,
      periods,
      periodsSources,
      TestComposition.gazetteer,
      TestComposition.gazetteerFiles,
      TestComposition.gazetteerLimits,
      TestComposition.gazetteerSettings,
      basemap,
      basemapSite
    )

  def composition(
      places: PlaceService,
      placesLimits: PlacesControllers.Limits,
      periods: PeriodService,
      periodsSources: PeriodsSources
  ): Composition^ =
    memory(
      TestComposition.noConverter,
      places = places,
      placesLimits = placesLimits,
      periods = periods,
      periodsSources = periodsSources
    )

  def composition(
      places: PlaceService,
      placesLimits: PlacesControllers.Limits,
      periods: PeriodService,
      periodsSources: PeriodsSources,
      gazetteer: GazetteerService,
      gazetteerFiles: Gazetteer.Files^,
      gazetteerLimits: GazetteerControllers.Limits,
      gazetteerSettings: CatalogueJobs.Settings,
      basemap: BasemapService = TestComposition.basemap,
      basemapSite: BasemapService.Site = TestComposition.basemapSite,
      events: EventService = TestComposition.events(catalogue),
      placeScope: PlaceScopeService = TestComposition.placeScope(catalogue),
      eventsLimits: EventsControllers.Limits = TestComposition.eventsLimits,
      attestations: AttestationService = TestComposition.attestations(catalogue),
      eventLinks: EventLinkService = TestComposition.eventLinks(catalogue),
      eventJobs: EventJobs^ = TestComposition.eventJobs(catalogue),
      sourcesOverride: Option[SourceService] = None,
      searchOverride: Option[SearchService] = None
  ): Composition^ =
    memory(
      TestComposition.noConverter,
      places = places,
      placesLimits = placesLimits,
      periods = periods,
      periodsSources = periodsSources,
      gazetteer = gazetteer,
      gazetteerFiles = gazetteerFiles,
      gazetteerLimits = gazetteerLimits,
      gazetteerSettings = gazetteerSettings,
      basemap = basemap,
      basemapSite = basemapSite,
      events = events,
      placeScope = placeScope,
      eventsLimits = eventsLimits,
      attestations = attestations,
      eventLinks = eventLinks,
      eventJobs = eventJobs,
      sourcesOverride = sourcesOverride,
      searchOverride = searchOverride
    )

  def converting(converter: Converter): Composition^ = memory(converter)

  def supervising(supervisor: ConverterSupervisor): Composition^ = memory(TestComposition.noConverter, supervisor)

  private def memory(
      converter: Converter,
      supervisor: ConverterSupervisor = ConverterSupervisor.none,
      places: PlaceService = PlaceService.InMemory(
        catalogue,
        GeometryCodec(),
        GazetteerService.ToleranceKm(10.0),
        candidates = Place.Search.Candidates(200)
      ),
      placesLimits: PlacesControllers.Limits = TestComposition.placesLimits,
      periods: PeriodService = PeriodService.InMemory(transactions.cell(PeriodService.State(Vector.empty, Map.empty))),
      periodsSources: PeriodsSources = TestComposition.noPeriodsSources,
      gazetteer: GazetteerService = TestComposition.gazetteer,
      gazetteerFiles: Gazetteer.Files^ = TestComposition.gazetteerFiles,
      gazetteerLimits: GazetteerControllers.Limits = TestComposition.gazetteerLimits,
      gazetteerSettings: CatalogueJobs.Settings = TestComposition.gazetteerSettings,
      basemap: BasemapService = TestComposition.basemap,
      basemapSite: BasemapService.Site = TestComposition.basemapSite,
      events: EventService = TestComposition.events(catalogue),
      placeScope: PlaceScopeService = TestComposition.placeScope(catalogue),
      eventsLimits: EventsControllers.Limits = TestComposition.eventsLimits,
      attestations: AttestationService = TestComposition.attestations(catalogue),
      eventLinks: EventLinkService = TestComposition.eventLinks(catalogue),
      eventJobs: EventJobs^ = TestComposition.eventJobs(catalogue),
      sourcesOverride: Option[SourceService] = None,
      searchOverride: Option[SearchService] = None
  ): Composition^ =
    val originals =
      StoredOriginals(originals = Files.inMemory(Location.IngestOriginals), acquired = Files.inMemory(Location.Spool))
    val sources = sourcesOverride.getOrElse(
      SourceService.InMemory(
        library,
        SourceService.Site(
          clock = TestComposition.clock,
          passages = TestComposition.passages,
          fullText = Body.Length(60000),
          chunk = Body.Length(4000),
          mentions = ArticleMentioning(articles),
          ids = Ids(TestComposition.clock, Random(7)),
          origin = TestComposition.origin
        ),
        referrers = Source.Referrer.Holding(
          Vector(
            MediaReferrer.InMemory(library, TestComposition.clock),
            AttestationSourceReferrer.Held(Attestation.SourceReferences.InMemory(catalogue)),
            EventSourceReferrer.Held(Event.SourceReferences.InMemory(catalogue))
          )
        ),
        placement = Some(FindingPlaces.InMemory(catalogue, GeometryCodec(), GazetteerService.ToleranceKm(10.0)))
      )
    )
    serving(
      sources = sources,
      storedConversion = Some(
        ConversionService.InMemory(
          transactions,
          sources,
          AssetService.InMemory(
            library,
            Source.Media(),
            AssetService.Site(TestComposition.clock, Ids(TestComposition.clock, Random(79)), TestComposition.origin)
          )
        )
      ),
      search = searchOverride.getOrElse(
        SearchService.InMemory(
          state = library,
          placed = transactions.cell(Vector.empty),
          site = SearchService.Site(
            places = TestComposition.placeScope(catalogue),
            snippet = TestComposition.searching.snippet.words,
            goals = searchGoals
          )
        )
      ),
      findings = FindingService.InMemory(library, sources),
      citations = CitationService.InMemory(
        library,
        CitationService.Site(
          sources = sources,
          articles = ArticleTitles(articles),
          depth = Cited.Graph.Depth(2),
          deepest = Cited.Graph.Depth(4)
        )
      ),
      sourceArticles = ArticleTitles(articles),
      originals = originals,
      items = ingestItems,
      converter = converter,
      supervisor = supervisor,
      places = places,
      placesLimits = placesLimits,
      periods = periods,
      periodsSources = periodsSources,
      gazetteer = gazetteer,
      gazetteerFiles = gazetteerFiles,
      gazetteerLimits = gazetteerLimits,
      gazetteerSettings = gazetteerSettings,
      basemap = basemap,
      basemapSite = basemapSite,
      events = events,
      placeScope = placeScope,
      eventsLimits = eventsLimits,
      attestations = attestations,
      eventLinks = eventLinks,
      eventJobs = eventJobs
    )

  def serving(
      sources: SourceService,
      findings: FindingService,
      citations: CitationService,
      storedAssets: Option[AssetService] = None,
      storedFigureLicences: Option[FigureService] = None,
      storedIllustrations: Option[IllustrationService] = None,
      storedCovers: Option[CoverService] = None,
      storedConversion: Option[ConversionService] = None,
      storedMediaTransactions: Option[SharedTransactor & Savepoints] = None,
      storedCards: Option[CardService] = None,
      storedCoverCandidates: Option[CoverCandidates] = None,
      storedCoverThumbnails: Option[NewFigure.Thumbnails^] = None,
      storedPictures: Option[PictureService] = None,
      storedMedia: Option[ReadService] = None,
      storedAssetLinks: Option[AssetLinkService] = None,
      storedMediaIdentity: Option[IdentityService] = None,
      storedBookmarks: Option[BookmarkService] = None,
      storedSourceChecks: Option[SourceChecks] = None,
      storedLicences: Option[LicenceCheck] = None,
      storedFindingChecks: Option[FindingCheckService] = None,
      storedPlaceChecks: Option[PlaceCheckService] = None,
      sourceArticles: Articles = Articles.none,
      query: QueryService = TestComposition.query,
      search: SearchService = SearchService.InMemory(
        state = transactions.cell(LibraryState.empty),
        placed = transactions.cell(Vector.empty),
        site = SearchService.Site(
          places = TestComposition.placeScope(catalogue),
          snippet = TestComposition.searching.snippet.words,
          goals = searchGoals
        )
      ),
      corpus: Option[Root] = None,
      queues: QueueService = QueueService.InMemory(
        transactions.cell(Vector.empty),
        Carried.Site(TestComposition.clock, Ids(TestComposition.clock, Random(89)), TestComposition.origin)
      ),
      goals: GoalService = GoalService.InMemory(goalState, goalIdentity, goalSite),
      goalRecords: GoalRecordService = GoalRecordService.InMemory(goalState, goalIdentity, goalSite),
      agentStates: AgentStateService = AgentStateService.InMemory(transactions.cell(Map.empty), TestComposition.clock),
      agentStateLimits: Scratch.Limits = TestComposition.scratchLimits,
      agentGeneration: AgentGeneration = TestComposition.agentGeneration,
      agentHomes: Root = Root("target/agent-homes"),
      agentsAtStart: AgentGeneration.AtStart = AgentGeneration.AtStart.Leave,
      runTokens: RunTokens =
        RunTokens(TestComposition.clock, Random(TestComposition.runTokenSeed), SharedState(Vector.empty)),
      toolResultCaps: ToolResultCap = TestComposition.toolResultCaps,
      articleFollower: Article.Rename.Follower = Article.Rename.Follower.none,
      originals: Originals = StoredOriginals(
        originals = Files.inMemory(Location.IngestOriginals),
        acquired = Files.inMemory(Location.Spool)
      ),
      items: Ingest.Queue.Items = TestComposition.noItems,
      converter: Converter = TestComposition.noConverter,
      supervisor: ConverterSupervisor = ConverterSupervisor.none,
      places: PlaceService = PlaceService.InMemory(
        catalogue,
        GeometryCodec(),
        GazetteerService.ToleranceKm(10.0),
        candidates = Place.Search.Candidates(200)
      ),
      placesLimits: PlacesControllers.Limits = TestComposition.placesLimits,
      periods: PeriodService = PeriodService.InMemory(transactions.cell(PeriodService.State(Vector.empty, Map.empty))),
      periodsSources: PeriodsSources = TestComposition.noPeriodsSources,
      gazetteer: GazetteerService = TestComposition.gazetteer,
      gazetteerFiles: Gazetteer.Files^ = TestComposition.gazetteerFiles,
      gazetteerLimits: GazetteerControllers.Limits = TestComposition.gazetteerLimits,
      gazetteerSettings: CatalogueJobs.Settings = TestComposition.gazetteerSettings,
      basemap: BasemapService = TestComposition.basemap,
      basemapSite: BasemapService.Site = TestComposition.basemapSite,
      events: EventService = TestComposition.events(catalogue),
      placeScope: PlaceScopeService = TestComposition.placeScope(catalogue),
      eventsLimits: EventsControllers.Limits = TestComposition.eventsLimits,
      attestations: AttestationService = TestComposition.attestations(catalogue),
      eventLinks: EventLinkService = TestComposition.eventLinks(catalogue),
      eventJobs: EventJobs^ = TestComposition.eventJobs(catalogue),
      log: ServerLog = TestComposition.log
  ): Composition^ =
    val layers = Layers
      .of(reference, Layers.UserFile.none, Map.empty)
      .fold(problem => throw AssertionError(problem.toString), identity)
    val ingest =
      IngestConfig
        .settings(layers.resolved.withFallback(ConfigFactory.parseString(TestComposition.bundled)).resolve())
        .fold(problem => throw AssertionError(problem.toString), identity)
    val file = SettingsFile.InMemory(transactions.cell(None))
    val creditConfig = DataConfig
      .settings(
        layers.resolved.withFallback(ConfigFactory.parseString(TestComposition.bundled)).resolve()
      )
      .fold(problem => throw AssertionError(problem.toString), identity)
    val storageConfig = StorageConfig
      .settings(layers.resolved.withFallback(ConfigFactory.parseString(TestComposition.bundled)).resolve())
      .fold(problem => throw AssertionError(problem.toString), identity)
    val storageBudgets = StorageBudgetsConfig
      .read(layers.resolved.withFallback(ConfigFactory.parseString(TestComposition.bundled)).resolve())
      .fold(problem => throw AssertionError(problem.toString), identity)
    val settings = runtimeSettings.getOrElse(
      LayeredSettings(
        layers,
        ReferenceConf.of(reference).catalogue,
        file,
        DeclaredPluginSettings(plugins, getClass.getClassLoader)
      )
    )
    val jobs = jobService.getOrElse(
      JobService.InMemory(
        transactions.cell(Map.empty[Id[Job], Job]),
        TestComposition.clock,
        Ids(TestComposition.clock, Random(5))
      )
    )
    val queued = Ingest.Queue(sources, originals, jobs, items, ingest.limits.uploadBytes, details = StoredIngest)
    val owners = PersonalOwners
      .of(
        Vector(
          PersonalOwners.Targets.owned(Vector(GoalReferable(goals)), Vector.empty),
          PersonalOwners.Targets.owned(Vector(Event.Referable(events, TestComposition.eventReading)), Vector.empty),
          PersonalOwners.Targets.referable(
            PictureReferable(storedMediaIdentity.getOrElse(IdentityService.InMemory(library, Source.Media())))
          ),
          PersonalOwners.Targets.owned(Vector(Source.Referable(sources)), Vector(Source.Readable(sources))),
          PersonalOwners.Targets.owned(Vector(ArticleReferable(articles)), Vector(ArticleReadable(articles)))
        ),
        RecordService.InMemory(transactions.cell(Record.Fates.none))
      )
      .fold(problems => throw AssertionError(problems.toString), identity)
    val worklist = acquireItems.getOrElse(
      WorklistService.InMemory(transactions.cell(WorklistService.State.empty), TestComposition.clock)
    )
    val queue =
      Worker(queued, sources, originals, jobs, converter, Fulfilment(sources, worklist), publication = storedConversion)
    val bundledLayers = layers.resolved.withFallback(ConfigFactory.parseString(TestComposition.bundled)).resolve()
    val media = MediaConfig.settings(bundledLayers).fold(problem => throw AssertionError(problem.toString), identity)
    val mediaMaximum =
      LibraryConfig.settings(bundledLayers).fold(problem => throw AssertionError(problem.toString), _.maxPage)
    val mediaSite =
      AssetService.Site(TestComposition.clock, Ids(TestComposition.clock, Random(71)), TestComposition.origin)
    val scholarlySettings = DiscoveryConfig
      .scholarly(bundledLayers)
      .fold(problem => throw AssertionError(problem.toString), identity)
    val scholarly: Scholarly = HttpScholarly(upstreams, scholarlySettings)
    val assessed = assessments.getOrElse(
      AssessmentService.InMemory(transactions.cell(AssessmentService.State.empty), sources, TestComposition.clock)
    )
    val backups: BackupWiring^ = backupWiring match
      case Some(found) => found
      case None        => TestComposition.backups
    val maintenance: MaintenanceWiring^ = maintenanceWiring match
      case Some(found) => found
      case None        => TestComposition.maintenance(sources, backups)
    val bundles: BundleWiring^ = bundleWiring match
      case Some(found) => found
      case None        => TestComposition.bundles(bundledLayers, backups)
    Composition(
      findingPlacements =
        FindingPlacements.InMemory(catalogue, GeometryCodec(), Live.fixed(GazetteerService.ToleranceKm(10.0))),
      mediaTransactions = storedMediaTransactions.getOrElse(transactions),
      cardPictures = storedCards.getOrElse(
        CardService.InMemory(
          transactions,
          library,
          Source.Media(),
          PictureEquivalentsService.InMemory(catalogue, GeometryCodec())
        )
      ),
      cardSettings = Live.fixed(
        CardConfig.settings(bundledLayers).fold(problem => throw AssertionError(problem.toString), identity)
      ),
      coverCandidates = storedCoverCandidates.getOrElse(CoverCandidates.InMemory(library, Source.Media())),
      sourceDisplays = DisplayService.InMemory(library, Source.Media(), TargetFacts.Known[LibraryState](Map.empty)),
      openLibrary = OpenLibraryService.InMemory(
        transactions,
        AssetService.InMemory(library, Source.Media(), mediaSite),
        PictureService.InMemory(library, Source.Media(), TargetFacts.Known[LibraryState](Map.empty), mediaSite),
        DisplayService.InMemory(library, Source.Media(), TargetFacts.Known[LibraryState](Map.empty)),
        ImportService.InMemory(library, Source.Media(), TestComposition.clock)
      ),
      openLibrarySettings = Live.fixed(
        OpenLibraryConfig.settings(bundledLayers).fold(problem => throw AssertionError(problem.toString), identity)
      ),
      assetLinks = storedAssetLinks.getOrElse(
        AssetLinkService.InMemory(
          library,
          Source.Media(),
          Source.LinkAliases(LinkAliases.Known[LibraryState](Map.empty, Map.empty)),
          mediaSite
        )
      ),
      assets = storedAssets.getOrElse(
        AssetService.InMemory(
          library,
          Source.Media(),
          mediaSite
        )
      ),
      figureMeasure = FigureHeader,
      figureLicences =
        storedFigureLicences.getOrElse(FigureService.InMemory(library, Source.Media(), TestComposition.clock)),
      illustrations = storedIllustrations.getOrElse(
        IllustrationService.InMemory(
          transactions,
          storedAssets.getOrElse(AssetService.InMemory(library, Source.Media(), mediaSite)),
          storedPictures.getOrElse(
            PictureService.InMemory(library, Source.Media(), TargetFacts.Known[LibraryState](Map.empty), mediaSite)
          ),
          DisplayService.InMemory(library, Source.Media(), TargetFacts.Known[LibraryState](Map.empty)),
          SourceIllustrations(sources)
        )
      ),
      illustrationRules = Live.fixed(
        IllustrationConfig.settings(bundledLayers).fold(problem => throw AssertionError(problem.toString), identity)
      ),
      illustrationThumbnails = storedCoverThumbnails match
        case Some(found) => found
        case None        =>
          new NewFigure.Thumbnails:
            def thumbnail(figure: NewFigure): Either[Problems, NewFigure] =
              Left(NonEmptyVector.one(CoverService.Problem.NotImage))
      ,
      covers = storedCovers.getOrElse(
        CoverService.InMemory(
          transactions,
          storedAssets.getOrElse(AssetService.InMemory(library, Source.Media(), mediaSite)),
          storedPictures.getOrElse(
            PictureService.InMemory(library, Source.Media(), TargetFacts.Known[LibraryState](Map.empty), mediaSite)
          ),
          DisplayService.InMemory(library, Source.Media(), TargetFacts.Known[LibraryState](Map.empty))
        )
      ),
      coverFiles = CoverFiles(
        media.media.maxBytes,
        storedCoverThumbnails match
          case Some(found) => found
          case None        =>
            new NewFigure.Thumbnails:
              def thumbnail(figure: NewFigure): Either[Problems, NewFigure] =
                Left(NonEmptyVector.one(CoverService.Problem.NotImage))
      ),
      assetLimit = media.limits.assetBytes,
      mediaReads = storedMedia.getOrElse(ReadService.InMemory(library, Source.Media(), Like.Folding.Unicode)),
      pictures = storedPictures.getOrElse(
        PictureService.InMemory(
          library,
          Source.Media(),
          TargetFacts.Known[LibraryState](Map.empty),
          mediaSite
        )
      ),
      pictureLimits = PictureControllers.Limits.of(mediaMaximum),
      imageSettings = Live.fixed(
        IiifConfig.settings(bundledLayers).fold(problem => throw AssertionError(problem.toString), identity)
      ),
      bundles = bundles,
      merges = TestComposition.merges(bundledLayers, backups),
      openWork = domain.automation.subjects.OpenWorkService
        .InMemory(transactions.cell(domain.automation.subjects.OpenWork.Snapshot.empty)),
      settings = settings,
      authentication = TestComposition.authentication(
        Access(
          trusted = trusted,
          authenticated = keyed.networks,
          refused = Vector.empty,
          proxies = Vector.empty,
          hosts = Vector.empty,
          origins = Vector.empty,
          key = keyed.key,
          delegate = None
        ),
        trusted
      ),
      roles = Roles
        .of(TestComposition.roles, trustedAs, ServerPolicy.known)
        .fold(problems => throw AssertionError(problems.toString), identity),
      systemRoles = SystemRolesConfig
        .roles(ConfigFactory.parseResources("reference.conf").resolve(), ServerPolicy.known)
        .fold(problems => throw AssertionError(problems.toString), identity),
      info = Info(Info.Name("Histmersion"), Info.Version("test")),
      build = About.Build(
        version = Info.Version("test"),
        gitCommit = None,
        commitDate = None,
        dirty = About.Build.Dirty(literal = false),
        licence = Some(About.Build.Licence("AGPL-3.0-or-later")),
        sourceUrl = Some(About.Build.Source("https://github.com/histmersion/histmersion"))
      ),
      schema = Schema.Version("116"),
      jobs = jobs,
      maintenance = maintenance,
      ui = bundledUi,
      webBuild = TestComposition.build,
      articles = articles,
      ledgers = ledgers,
      subjects = subjects,
      bookmarks = storedBookmarks.getOrElse(
        BookmarkService.InMemory(
          transactions.cell(Map.empty[Id[Bookmark], Bookmark]),
          BookmarkService.Site(
            TestComposition.clock,
            Ids(TestComposition.clock, Random(17)),
            TestComposition.origin,
            owners.referables
          )
        )
      ),
      notes = NoteService.InMemory(
        transactions.cell(Map.empty[Id[Note], Note]),
        NoteService.Site(
          clock = TestComposition.clock,
          ids = Ids(TestComposition.clock, Random(23)),
          origin = TestComposition.origin,
          referables = owners.referables
        )
      ),
      reading = ReadingService.InMemory(
        transactions.cell(Map.empty[(Personal.Owner, Reference.Kind, Target.Key), ReadMark]),
        ReadingService.Site(
          clock = TestComposition.clock,
          ids = Ids(TestComposition.clock, Random(29)),
          origin = TestComposition.origin,
          referables = owners.referables,
          readables = owners.readables
        )
      ),
      seen = SeenService.InMemory(
        state = transactions.cell(Map.empty[Seen.Board, Personal.Time]),
        clock = TestComposition.clock
      ),
      periods = periods,
      periodsSources = periodsSources,
      periodsBounds = TestComposition.periodsBounds,
      mapTiles = Live.fixed(
        tileService.getOrElse(
          MapTileService.InMemory(
            catalogue,
            MvtWriter(),
            Live.fixed(TestComposition.tileSettings),
            events,
            GeometryCodec(),
            SiteTypeDecoder(),
            media = Some(MediaMapLayer.InMemory(library, Source.Media(), PictureMapProjection()))
          )
        )
      ),
      places = places,
      siteTypes = siteTypes,
      placesLimits = placesLimits,
      placeScope = placeScope,
      mediaImportTargets =
        ImportCatalogue(transactions, PictureCatalogueService.InMemory(catalogue, GeometryCodec()), findings),
      mediaImports = ImportService.InMemory(library, Source.Media(), TestComposition.clock),
      mediaStore = MediaStore.InMemory(
        library,
        PictureService.InMemory(library, Source.Media(), TargetFacts.Known[LibraryState](Map.empty), mediaSite),
        DisplayService.InMemory(library, Source.Media(), TargetFacts.Known[LibraryState](Map.empty)),
        ImportService.InMemory(library, Source.Media(), TestComposition.clock),
        PictureCategoryService.InMemory(catalogue)
      ),
      mediaImportSettings = Live.fixed(
        ImportConfig.settings(bundledLayers).fold(problem => throw AssertionError(problem.toString), identity)
      ),
      mediaLicences = Live.fixed(
        LicenceConfig.settings(bundledLayers).fold(problem => throw AssertionError(problem.toString), identity)
      ),
      events = events,
      eventsLimits = eventsLimits,
      attestations = attestations,
      eventLinks = eventLinks,
      eventJobs = eventJobs,
      gazetteer = gazetteer,
      gazetteerFiles = gazetteerFiles,
      gazetteerLimits = gazetteerLimits,
      gazetteerSettings = gazetteerSettings,
      basemap = basemap,
      basemapSite = basemapSite,
      credits = Credits(creditConfig.credits.map(_.defined)),
      backups = backups,
      relinkRecord = relinkRecord,
      storageReports = FileStorageReports(
        Composition.dataRegistry,
        dataRoots,
        discovery,
        Live.fixed(storageConfig.limits),
        TestComposition.clock,
        TestComposition.volumes
      ),
      storageBudgets = Live.fixed(storageBudgets),
      physicalStats = physicalStats,
      clock = compositionClock,
      listLimit = livePageSize.getOrElse(Live.fixed(Paging.Size(200))),
      jobLimits = Job.Limits(standard = Job.Limit(50), most = Job.Limit(500)),
      activityLimits = Timeline.Limits(standard = Timeline.Limit(30), most = Timeline.Limit(500)),
      liveEvents = liveEvents,
      noteLength = Live.fixed(Note.Length(50000)),
      mcpLimits = Live.fixed(mcpLimits),
      sources = sources,
      originals = originals,
      search = search,
      sourcePlaces = SourcePlacesService.InMemory(transactions.cell(Vector.empty)),
      searchLimits = TestComposition.searching,
      timeline = LibraryConfig
        .timeline(layers.resolved.withFallback(ConfigFactory.parseString(TestComposition.bundled)).resolve())
        .fold(problem => throw AssertionError(problem.toString), identity),
      query = query,
      ingestQueue = queue,
      uploadLimit = ingest.limits.uploadBytes,
      corpus = corpus,
      queues = queues,
      goals = goals,
      goalRecords = goalRecords,
      agentStates = agentStates,
      approvals = ApprovalService.InMemory(transactions, transactions.cell(Vector.empty), TestComposition.clock),
      approvalProposals = StoredProposals(),
      managerStore = Some(managers),
      scheduleStore =
        Some(ScheduleService.InMemory(transactions.cell(Vector.empty), transactions, managers, TestComposition.clock)),
      managersSettings = ManagersConfig
        .settings(layers.resolved.withFallback(ConfigFactory.parseString(LibraryOracleServer.bundled)).resolve())
        .toOption,
      focusStore = Some(
        FocusService.InMemory(transactions.cell(FocusService.State.empty), goals, queues, TestComposition.clock)
      ),
      schedulerStore = Some(
        SchedulerService.InMemory.store(
          transactions.cell(Option.empty[SchedulerService.Chosen]),
          TestComposition.clock
        )
      ),
      schedulerSettings = SchedulerConfig
        .read(
          ConfigFactory
            .parseString("histmersion.agents.scheduler { type-weights = \"\", type-priorities = \"\" }")
            .withFallback(layers.resolved)
            .withFallback(ConfigFactory.parseString(LibraryOracleServer.bundled))
            .resolve()
        )
        .toOption,
      focusSettings = FocusConfig
        .settings(layers.resolved.withFallback(ConfigFactory.parseString(LibraryOracleServer.bundled)).resolve())
        .toOption,
      approvalSettings = Live.fixed(
        ApprovalConfig
          .read(layers.resolved.withFallback(ConfigFactory.parseString(LibraryOracleServer.bundled)).resolve())
          .fold(problem => throw AssertionError(problem.toString), _.settings)
      ),
      agentStateLimits = Live.fixed(agentStateLimits),
      agentGeneration = Live.fixed(agentGeneration),
      agentHomes = agentHomes,
      agentsAtStart = agentsAtStart,
      runTokens = runTokens,
      toolResultCaps = Live.fixed(toolResultCaps),
      articleFollower = articleFollower,
      findings = findings,
      citations = citations,
      sourceArticles = sourceArticles,
      sourceNotes = NoteYaml(),
      doiResolver = Source.Doi.Resolver("https://doi.org/"),
      reloading = Reloading(
        runtimeGraph.getOrElse(Graph[Layers, Http^{}](layers, TestComposition.clock)),
        settings,
        Reload.Drain(0L)
      )(using
        TestComposition.offline
      ),
      restarter = Restarter.manual,
      converterSupervisor = supervisor,
      plugins = plugins,
      pluginHttp = outbound,
      pluginGuard = Guarded(java.time.Duration.ofSeconds(5L), TestComposition.clock, ProviderCalled.Journal.none),
      upstreamQuotas = quotaStore.getOrElse(
        UpstreamQuotaService.InMemory(transactions.cell(Option.empty[CoreQuota.State]), TestComposition.clock)
      ),
      coreLimits = Live.fixed(
        config.library.CoreBudgetConfig
          .settings(bundledLayers)
          .fold(error => throw IllegalArgumentException(error.toString), _.limits)
      ),
      decisionModes = Live.fixed(
        config.library.OpenWorkConfig
          .read(bundledLayers)
          .fold(error => throw IllegalArgumentException(error.toString), _.automatic)
      ),
      upstreamBudgets = UpstreamBudget.Lender.withheld,
      worklist = worklist,
      candidates = candidateStore.getOrElse(
        CandidateService.InMemory(transactions.cell(CandidateService.State.empty), TestComposition.clock)
      ),
      attempts = acquireAttempts.getOrElse(AttemptService.InMemory(transactions.cell(Map.empty), worklist)),
      acquisitionClock = TestComposition.clock,
      verdictSettings = Live.fixed(
        Verdict.Settings(
          every = Duration.ofDays(7L),
          retry = Duration.ofHours(6L),
          giveUpChecks = Verdict.Failures(5),
          giveUpAfter = Duration.ofDays(14L)
        )
      ),
      acquisitionGeneration = new Live[Option[Attempt.Generation]]:
        def current: Option[Attempt.Generation] = Some(fetching.generation)
      ,
      recheckSettings =
        Live.fixed(Recheck.Settings(perPass = Recheck.Count(3), perDay = Recheck.Count(40), kept = Attempt.Kept(20))),
      recheckSchedule = Live.fixed(
        config.library.RecheckConfig
          .schedule(bundledLayers)
          .fold(error => throw IllegalArgumentException(error.toString), identity)
      ),
      sweepSettings = Live.fixed(
        CandidateSweepConfig
          .read(bundledLayers)
          .fold(error => throw IllegalArgumentException(error.toString), _.settings)
      ),
      searching = candidateSearching,
      candidateLimits = Live.fixed(CandidateService.Limits(defaultSize = Paging.Size(20), maximum = Paging.Size(500))),
      research = ResearchConfig(
        coverageSources = Search.Selection.Most(1000),
        coverageReasonChars = Article.Rationale.Chars(500),
        articleVersions = Article.Version.Most(20),
        articleSummaryChars = Article.Summary.Chars(80)
      ),
      ids = Ids(TestComposition.clock, Random(31)),
      origin = TestComposition.origin,
      discovery = Discovery(
        sources,
        scholarly,
        assessed,
        DiscoveryConfig.settings(bundledLayers).fold(problem => throw AssertionError(problem.toString), identity)
      ),
      retractions = Retraction.Mirror(scholarly, assessed, scholarlySettings.retractions),
      fetching = fetching,
      acquirePolicy = Live.fixed(acquirePolicy),
      log = log,
      sourceChecks = storedSourceChecks.getOrElse(
        SourceChecks.InMemory(
          library,
          SourceChecks.Site(
            sources = sources,
            suggestions = LibraryConfig
              .checks(bundledLayers)
              .fold(problem => throw AssertionError(problem.toString), _.suggestions),
            budget = LibraryConfig
              .settings(bundledLayers)
              .fold(problem => throw AssertionError(problem.toString), _.reindexChars),
            parser = MarkdownParser.tables
          )
        )
      ),
      licences = storedLicences.getOrElse(LicenceCheck.InMemory(library, Source.Media())),
      findingChecks = storedFindingChecks.getOrElse(
        FindingCheckService.InMemory(catalogue, GeometryCodec(), TestComposition.findingCheckSettings)
      ),
      placeChecks = storedPlaceChecks.getOrElse(
        PlaceCheckService.InMemory(catalogue, GeometryCodec(), TestComposition.placeCheckSettings)
      ),
      lintLimit = Live.fixed(
        LintConfig.read(bundledLayers).fold(problem => throw AssertionError(problem.toString), identity)
      )
    )

  def bundledUi: Ui =
    val stream = getClass.getClassLoader.getResourceAsStream("reference.conf")
    val bundled =
      try String(stream.readAllBytes(), "UTF-8")
      finally stream.close()
    Layers
      .of(bundled, Layers.UserFile.none, Map.empty)
      .flatMap(layers => Ui.of(layers.resolved))
      .fold(problem => throw AssertionError(problem.toString), identity)

object TestComposition:
  def bundled: String =
    val stream = getClass.getClassLoader.getResourceAsStream("reference.conf")
    try String(stream.readAllBytes(), UTF_8)
    finally stream.close()

  def scratchLimits: Scratch.Limits = Scratch.Limits(Scratch.Digits(1000), Scratch.Bytes(1048576))

  def toolResultCaps: ToolResultCap =
    ToolResultCap(ToolResultCap.Chars(8000), ToolResultCap.Chars(4000), ToolResultCap.Rows(50))

  def agentGeneration: AgentGeneration =
    AgentGeneration.served(
      AgentGeneration
        .Served(publicUrl = AgentGeneration.Url("http://localhost:8000"), agentMcp = AgentGeneration.Url("")),
      claudeMod = AgentGeneration.Mod.On,
      interactiveMod = AgentGeneration.Mod.Off,
      codexToolOutputTokens = AgentGeneration.Tokens(6000),
      codexBase = AgentGeneration.CodexBase.Lean,
      homepage = AgentGeneration.Url("https://github.com/histmersion/histmersion"),
      author = AgentGeneration.Author("Histmersion"),
      opencodeSchema = AgentGeneration.Url("https://opencode.ai/config.json")
    )

  def merges(config: Config, backups: BackupWiring^): MergeWiring =
    val settings = HistoryConfig.read(config).fold(error => throw AssertionError(error.toString), identity)
    val memory = SharedMemory()
    val labels = new History.Labels:
      def target(reference: History.Reference): Either[Problems, Option[Id[Record]]] =
        val _ = reference
        Right(None)
      def names(
          records: Set[History.Key]
      ): Either[Problems, Map[History.Key, PlanRelabels.Label]] =
        val _ = records
        Right(Map.empty)
      def redirects(record: Id[Record]): Either[Problems, Vector[Alias]] =
        val _ = record
        Right(Vector.empty)
      def counts(
          merges: Set[Id[History.Merge]]
      ): Either[Problems, Map[Id[History.Merge], Report.Count]] =
        val _ = merges
        Right(Map.empty)
    MergeWiring(
      Session.Service.InMemory(memory.cell(Map.empty), clock, backups.permit),
      History.InMemory(memory.cell(History.State.empty), labels),
      Live.fixed(settings),
      MergeApplyRuns.InMemory(
        JobService.InMemory(memory.cell(Map.empty[Id[Job], Job]), clock, Ids(clock, Random(87))),
        memory.cell(())
      ),
      Live.fixed(MergeConfig.waitForRequest(config).fold(error => throw AssertionError(error.toString), identity))
    )

  def tileSettings: MapTileService.Settings =
    val config = ConfigFactory.parseString(TestComposition.bundled).resolve()
    val tiles = MapTilesConfig.settings(config).fold(p => throw AssertionError(p.toString), identity)
    val places = PlacesConfig.settings(config).fold(p => throw AssertionError(p.toString), identity)
    MapTilesComponents.settings(tiles, places).fold(p => throw AssertionError(p.toString), identity)

  def bundles(config: Config, backups: BackupWiring^): BundleWiring^ =
    val settings = BundlesConfig.read(config).fold(error => throw AssertionError(error.toString), identity)
    val archives = StoredBundles(
      Files.inMemory(Location.Bundles),
      BundleWiring.unbound(Composition.dataRegistry),
      settings,
      Schema.Version("116"),
      BundleEncoding.withManifests(ManifestEncoding()),
      clock
    )
    val origins = OriginService.InMemory(Some(Origin(origin, None, Record.Time.lift.carried(Source.Time.of(clock)))))
    val memory = SharedMemory()
    val previous = memory.cell(MergeHistory.State.empty)
    val foundation = MergeRule.Set.Foundation(
      origins,
      IdentityExchange.InMemory(memory.cell(IdentityExchange.State.empty)),
      MergeHistory.InMemory(previous),
      memory
    )
    val snapshots = MergeRule.Set
      .of(Composition.dataRegistry, Vector.empty, foundation)
      .fold(problems => throw AssertionError(problems.toString), identity)
    val plans = MergePlans.InMemory(MergePlanner.InMemory(memory.cell(()), snapshots), snapshots, archives)
    val mergeSettings = MergeConfig.read(config).fold(error => throw AssertionError(error.toString), identity)
    BundleWiring(
      BundleService.InMemory(archives, backups.permit),
      origins,
      Live.fixed(settings),
      backups.permit,
      BundleWiring.Planning(plans, Live.fixed(mergeSettings)),
      ImportedBundles.InMemory(
        memory.cell(()),
        snapshots,
        archives,
        StoredImports(Vector.empty, Files.inMemory(Location.Scratch), settings.chunk, Composition.dataRegistry),
        Vector.empty,
        ImportHistory
          .InMemory(memory.cell(History.State.empty), previous, Carried.Site(clock, Ids(clock, Random(83)), origin)),
        backups.permit
      ),
      new BundleWiring.Applying:
        def service(backup: MergeApply.Backups): MergeApply^ =
          MergeApply.InMemory(
            memory.cell(()),
            snapshots,
            archives,
            StoredImports(Vector.empty, Files.inMemory(Location.Scratch), settings.chunk, Composition.dataRegistry),
            Vector.empty,
            backup,
            MergeApply.Journal.InMemory(
              memory.cell(History.State.empty),
              previous,
              memory.cell(Map.empty),
              Carried.Site(clock, Ids(clock, Random(89)), origin)
            ),
            new MergeApply.FollowUps:
              def record(plan: MergePlanner.Result, merge: Id[History.Merge], backup: Backup.File, creator: Creator)(
                  using
                  WriteTx,
                  Granted.SettingsWrite
              ): Either[Problems, MergeApply.Followed] =
                val _ = (plan, merge, backup, creator)
                Right(MergeApply.Followed(Vector.empty, Report.LogEntry(1)))
            ,
            backups.permit
          )
    )

  def backups: BackupWiring^ =
    val archives = StoredArchives(
      Files.inMemory(Location.Backups),
      new StoredArchives.Dump:
        def write(reservation: Files.Reservation^): Either[Problems, Unit] =
          reservation.write(Content.utf8("PGDMP test archive"))
      ,
      clock,
      Files.Count(1024L)
    )
    val permit = Permit()
    val service = BackupService.InMemory(archives, permit)
    BackupWiring(
      service,
      BackupJobs(service, clock),
      Live.fixed(
        Backup.Settings(
          directory = Root("temporary-backups"),
          tools = Root("tools"),
          timeout = Duration.ofSeconds(30),
          waitForRequest = Duration.ZERO,
          keep = Backup.Keep(2),
          drain = Duration.ofSeconds(1),
          restore = Restore.Settings(timeout = Duration.ofSeconds(30), jobs = Restore.Jobs(1))
        )
      ),
      Live.fixed(StreamResponse.ChunkSize(1024)),
      Live.fixed(Files.Count(1024L)),
      permit,
      new MergeApply.Backups:
        def create(creator: Creator)(using granted: Granted.SettingsWrite): Either[Problems, Backup.File] =
          val _ = (creator, granted)
          archives.create(Backup.Time.now(clock), Backup.Keep(2)).map(_.file)
    )
  def maintenance(sources: SourceService, backups: BackupWiring^): MaintenanceWiring^ =
    val registered = Composition.dataRegistry.tables.map(_._2.name).toSet
    val budget = Check.Budget(100000)
    val site = new Maintenance.Site:
      def prepare(file: Backup.File): Either[Problems, Restore.Prepared^] =
        Left(NonEmptyVector.one(Backup.Refused.Missing(file)))
      def guarded(): Either[Problems, Maintenance.Rows] = sources.citekeys.map(Maintenance.Rows.counted(_))
      def exclusive[A](prepared: Restore.Prepared^, patience: Duration, creator: Creator)(
          work: (Maintenance.Quiet^, Restore.Prepared^) -> Either[Problems, A]
      )(using Granted.SettingsWrite): Either[Problems, A] = Left(NonEmptyVector.one(Maintenance.Refused.Stopped))
      def tables(): Either[Problems, Set[Schema.Table]] = Right(registered)
      def vacuum(table: Schema.Table, analyze: Schema.Analyze): Either[Problems, Maintenance.Vacuumed] =
        val _ = analyze
        val stats = Schema.Statistics(Schema.DeadRows(0L), Schema.Bytes(0L))
        Right(Maintenance.Vacuumed(table, stats, stats, Backup.Elapsed(0L)))
      def reindex(slice: Maintenance.Slice, creator: Creator)(using
          Granted.SettingsWrite
      ): Either[Problems, Maintenance.Reindexed] =
        sources.reindexed(slice, budget, creator)
    MaintenanceWiring(
      Live.fixed(Maintenance.Settings(Vector(Schema.Table("sources")))),
      Live.fixed(budget),
      Writes.open,
      new MaintenanceWiring.Factory:
        def apply(
            owners: Maintenance.Owners,
            recovery: Maintenance.Recovery,
            supervisor: Option[RunSupervisor]
        ): MaintenanceService =
          val _ = owners
          val _ = recovery
          val _ = supervisor
          MaintenanceService.InMemory(site, backups.permit, registered)
    )
  def query: QueryService = QueryService.InMemory(Vector.empty, Map.empty, clock)

  def searching: Search.Limits = Search.Limits(
    page = Paging.Size(20),
    most = Paging.Size(500),
    snippet = Search.SnippetChars(240),
    points = Search.Points(4000)
  )
  def noConverter: Converter = new Converter:
    def convert(original: Originals.Download, quality: Converter.Quality): Either[Problems, Converter.Document] =
      Left(NonEmptyVector.one(Converter.Problem.Refused))

  def noCopies: Fetching = new Fetching:
    def generation: Attempt.Generation = Attempt.Generation("offline")
    def fetch(wanted: Fetching.Wanted, path: Fetching.Path): Fetching.Fetched = Fetching.Fetched.Missing(Vector.empty)

  def legalOnly: Acquiring.Policy =
    Acquiring.Policy(unauthorised = Acquiring.Allowance.Withheld)

  def noItems: Ingest.Queue.Items = new Ingest.Queue.Items:
    def check(item: Ingest.Item): Either[Problems, Unit] =
      Left(NonEmptyVector.one(Ingest.Problem.MissingItem(item)))

  final case class Keyed(networks: Vector[Access.Network], key: Option[Secret[Access.Written]])

  def noPeriodsSources: PeriodsSources =
    PeriodsSources(
      seedDocument = () => Right(PeriodsOperations.DatasetBody("""{"authorities":{}}""")),
      download = _ => Left(NonEmptyVector.one(HistoricalPeriod.Problem.UnknownSource)),
      collections = Vector.empty
    )

  def bundledPlugins: Live[PluginSet] =
    val layers = Layers
      .of(TestComposition.bundled, Layers.UserFile.none, Map.empty)
      .fold(problem => throw AssertionError(problem.toString), identity)
    val settings = PluginHostConfig
      .settings(layers.resolved)
      .fold(problem => throw AssertionError(problem.toString), identity)
    Live.fixed(
      PluginBoot(getClass.getClassLoader, settings, Map.empty, clock, IdSource.counting(clock.instant()))
        .generation(layers.resolved, PluginSet.empty, PluginSet.Rebuild.Everything)(using offline)
    )

  def bundledEvents: EventsConfig =
    val stream = getClass.getClassLoader.getResourceAsStream("reference.conf")
    val bundled =
      try String(stream.readAllBytes(), "UTF-8")
      finally stream.close()
    Layers
      .of(bundled, Layers.UserFile.none, Map.empty)
      .left
      .map(_.toString)
      .flatMap(layers => EventsConfig.settings(layers.resolved).left.map(_.toString))
      .fold(problem => throw AssertionError(problem), identity)

  def events(state: SharedState[CatalogueState]): EventService =
    EventService.InMemory(
      state,
      geometry = GeometryCodec(),
      proximity = EventService.Proximity(
        linksKm = EventService.Tolerance.Km(150.0),
        linksYears = EventService.Tolerance.Years(100L),
        findingsLimit = EventService.Limit(12),
        leadsKm = EventService.Tolerance.Km(300.0),
        leadsYears = EventService.Tolerance.Years(100L)
      ),
      clock = clock,
      ids = Ids(clock, Random(61)),
      catalogues = EventComponents.catalogueInfos(bundledEvents)
    )

  def placeScope(state: SharedState[CatalogueState]): PlaceScopeService =
    PlaceScopeService.InMemory(state)

  def proximity: EventService.Proximity =
    EventService.Proximity(
      linksKm = EventService.Tolerance.Km(150.0),
      linksYears = EventService.Tolerance.Years(100L),
      findingsLimit = EventService.Limit(12),
      leadsKm = EventService.Tolerance.Km(300.0),
      leadsYears = EventService.Tolerance.Years(100L)
    )

  def linkSettings: EventLinkService.Settings =
    val links = bundledEvents.links
    EventLinkService.Settings(
      weights = EventMatcher.Weights(
        km = EventMatcher.Weights.Km.lift.carried(links.km),
        years = EventMatcher.Weights.Years.lift.carried(links.years),
        name = EventMatcher.Weights.Name.lift.carried(links.nameWeight),
        finding = EventMatcher.Weights.Finding.lift.carried(links.findingWeight),
        minScore = EventMatcher.Weights.MinScore.lift.carried(links.minScore),
        minNameChars = EventMatcher.Weights.MinNameChars.lift.carried(links.minNameChars),
        maxCandidates = EventMatcher.Weights.MaxCandidates.lift.carried(links.maxCandidates),
        sourcesPerName = EventMatcher.Weights.SourcesPerName.lift.carried(links.sourcesPerName),
        nearFindingsLimit = EventMatcher.Weights.NearFindingsLimit.lift.carried(links.nearFindings)
      ),
      passageTimeoutMs = Passage.Source.Search.TimeoutMs.lift.carried(passages.time)
    )

  def attestations(state: SharedState[CatalogueState]): AttestationService =
    AttestationService.InMemory(state)

  def eventLinks(state: SharedState[CatalogueState]): EventLinkService =
    EventLinkService.InMemory(
      state,
      GeometryCodec(),
      settings = Live.fixed(linkSettings)
    )

  def eventJobs(state: SharedState[CatalogueState]): EventJobs^ =
    eventJobs(
      EventImportService.InMemory(
        state = state,
        geometry = GeometryCodec(),
        clock = clock,
        ids = Ids(clock, Random(67)),
        catalogues = EventComponents.catalogueInfos(bundledEvents)
      ),
      eventLinks(state)
    )

  def eventJobs(
      store: EventImportService,
      links: EventLinkService,
      catalogues: EventJobs.Catalogues^ = EventJobs.Catalogues.unregistered
  ): EventJobs^ =
    EventJobs(
      store = store,
      catalogues = catalogues,
      links = links,
      settings = Live.fixed(
        EventComponents.jobSettings(bundledEvents).fold(problems => throw AssertionError(problems.toString), identity)
      ),
      clock = clock
    )

  def eventReading: Event.Referable.Reading =
    EventReading(
      Authorizer(
        new Authorizer.Policy:
          def permits(principal: Principal): Set[Grant.Name] = Set(Grant.CatalogueRead.name)
      )
    )

  def catalogueStanding: CatalogueStanding =
    CatalogueStanding(
      PluginContribution.Directory.of(installed = Map.empty, known = Map.empty),
      JobService.InMemory(SharedState(Map.empty[Id[Job], Job]), clock, Ids(clock, Random(41))),
      CatalogueStanding.Registered.none
    )

  def eventsLimits: EventsControllers.Limits =
    val stream = getClass.getClassLoader.getResourceAsStream("reference.conf")
    val bundled =
      try String(stream.readAllBytes(), "UTF-8")
      finally stream.close()
    val layers = Layers
      .of(bundled, Layers.UserFile.none, Map.empty)
      .left
      .map(_.toString)
      .fold(problem => throw AssertionError(problem), identity)
    val ui = Ui.of(layers.resolved).left.map(_.toString).fold(problem => throw AssertionError(problem), identity)
    val conf = EventsConfig
      .settings(layers.resolved)
      .left
      .map(_.toString)
      .fold(problem => throw AssertionError(problem), identity)
    EventsControllers.Limits(
      pageSize = EventsControllers.Limits.PageSize.lift.carried(searching.page),
      correctionsPageSize = EventsControllers.Limits.PageSize.lift.carried(conf.correctionsLimit),
      maxPage = EventsControllers.Limits.MaxPage.lift.carried(searching.most),
      fullSetMax = EventsControllers.Limits.FullSetMax.lift.carried(conf.fullSetMax),
      citingArticles = EventsControllers.Limits.CitingArticles.lift.carried(conf.citingArticles),
      mapLimit = EventsControllers.Limits.MapLimit.lift.carried(ui.events.mapLimit),
      outlineTolerance = EventsControllers.Limits.OutlineTolerance.lift.carried(ui.events.outlineToleranceDeg),
      leadsKm = EventsControllers.Limits.LeadsKm.lift.carried(conf.leads.km),
      leadsYears = EventsControllers.Limits.LeadsYears.lift.carried(conf.leads.years),
      nearby = EventComponents.nearby(conf)
    )

  def periodsBounds: PeriodoDataset.Bounds =
    PeriodoDataset.Bounds(minYear = Year(-3000000L), maxYear = Year(2100L))

  def offline: Http = Http.scripted(request => Left(NonEmptyVector.one(HttpProblem.Malformed(request.url))))

  def mcpLimits: Mcp.Limits = Mcp.Limits(Mcp.ResultMaxChars(100000), Mcp.ArgumentsMaxChars(67108864))

  def findingCheckSettings: FindingCheck.Settings =
    FindingCheck.Settings(
      placeholderMin = Geocode.PlaceholderMin(4),
      repairKm = FindingCheck.Km(100.0),
      tolerance = GazetteerService.ToleranceKm(10.0)
    )

  def placeCheckSettings: PlaceCheckService.Settings =
    PlaceCheckService.Settings(
      extant = PlacesConfig.pleiadesExtant,
      kinds = Vector(Place.Kind("region"), Place.Kind("polity"), Place.Kind("people")),
      batch = PlaceCheckService.Batch(2000),
      budget = PlaceCheckService.BudgetSeconds(20),
      tolerance = GazetteerService.ToleranceKm(10.0)
    )

  def gazetteer: GazetteerService =
    GazetteerService.InMemory(
      SharedState(CatalogueState.empty),
      GazetteerService.Site(
        placeholderMin = Geocode.PlaceholderMin(4),
        openStartWindowYears = Gazetteer.WindowYears(300),
        pointAreaKinds = Gazetteer.DefaultPointAreaKinds.toSet,
        batch = GazetteerService.BatchSize(1000)
      )
    )

  def gazetteerFiles: Gazetteer.Files^ =
    val folder = Files.inMemory(Location.GazetteerFolder)
    val _ = folder.write(Key("manifest.json"), Content.utf8("""{"extracts":[]}"""))
    StorageGazetteerFiles(
      manifestKey = Gazetteer.Files.Name("manifest.json"),
      folder = folder,
      extracts = Files.inMemory(Location.GazetteerExtracts),
      drop = Files.inMemory(Location.GazetteerDrop),
      seed = Files.inMemory(Location.GazetteerSeed),
      http = offline,
      grants = Grants.none
    )

  def gazetteerLimits: GazetteerControllers.Limits =
    GazetteerControllers.Limits(
      importBatch = GazetteerService.BatchSize(400),
      toleranceKm = GazetteerService.ToleranceKm(10.0)
    )

  def basemapSite: BasemapService.Site = BasemapService.Site(
    dir = Basemap.Status.Dir("Basemap"),
    bbox = Basemap.Status.Bbox("world"),
    fetchCommand = Basemap.Status.FetchCommand("histmersion basemap fetch"),
    mapMaxZoom = Basemap.Status.MapMaxZoom(16),
    tileCacheSeconds = BasemapService.TileCacheSeconds(86400),
    language = Basemap.Language("el"),
    sources = Vector(
      BasemapService.LayerSource(
        Basemap.Layer.Vector,
        Url("https://pmtiles.test/vector.pmtiles"),
        Basemap.Text("test attribution")
      )
    )
  )

  def basemap: BasemapService =
    BasemapService(
      StorageBasemapStore.inMemory,
      HttpBasemapFetch(
        offline,
        Grants.none,
        Response.Largest(1024L),
        Clock.fixed(Instant.EPOCH, ZoneOffset.UTC),
        PmTiles.ByteCount(1024L)
      ),
      basemapSite,
      terrainSampler
    )

  def terrainSampler: TerrainSampler = RasterTerrainSampler(
    TerrainSampler.Limits(
      bytes = TerrainSampler.Bytes(1048576L),
      pixels = TerrainSampler.Pixels(1048576),
      decoded = TerrainSampler.Decoded(8),
      rendered = TerrainSampler.Rendered(96),
      maximumDepth = TerrainSampler.Depth(6)
    )
  )

  def gazetteerSettings: CatalogueJobs.Settings =
    CatalogueJobs.Settings(
      batch = GazetteerService.BatchSize(1000),
      toleranceKm = GazetteerService.ToleranceKm(10.0),
      pointAreaKinds = Gazetteer.DefaultPointAreaKinds.toSet
    )

  def placesLimits: PlacesControllers.Limits = PlacesControllers.Limits(
    search = PlacesControllers.Limits.Search(20),
    children = PlacesControllers.Limits.Children(200),
    tree = PlacesControllers.Limits.Tree(500),
    treeDepth = PlacesControllers.Limits.TreeDepth(6),
    geoMax = PlacesControllers.Limits.GeoMax(2000),
    maxPage = PlacesControllers.Limits.MaxPage(500)
  )

  def owner: Roles.Name = Roles.Name("owner")
  def reader: Roles.Name = Roles.Name("reader")
  def researcher: Roles.Name = Roles.Name("researcher")

  def build: BuildId = BuildId("0123456789abcdef0123456789abcdef")

  def sessions: SessionKey =
    new SessionKey(
      SessionKey.Material.of("a test's session secret"),
      () => SessionKey.Material.of("a nonce"),
      clock,
      SessionKey.Lifetime(168L)
    )

  def authentication(access: Access, trusted: Vector[Access.Network]): ServerAuthentication =
    val keyed = ServerAuthentication(access, sessions)
    if trusted.isEmpty then keyed else TrustedAsKeyed(keyed)

  final private class TrustedAsKeyed(real: ServerAuthentication) extends ServerAuthentication:
    def principal(request: ServerRequest): Either[Problems, Principal] =
      real.principal(request).map {
        case Principal.Anonymous => Principal.Local
        case known @ (Principal.Local | Principal.Delegated | Principal.Person(_) | Principal.System(_)) => known
      }
    def reached(request: ServerRequest): Either[Problems, Unit] = real.reached(request)
    def opening(request: ServerRequest): ServerAuthentication.Opening = real.opening(request)
    def keyed(request: ServerRequest): Either[Problems, ServerAuthentication.Opened] = real.keyed(request)

  def roles: Map[Roles.Name, Vector[Roles.Permission]] = Map(
    owner -> Vector(Roles.Permission.every),
    reader -> Vector(
      Roles.Permission("instance.read"),
      Roles.Permission("settings.read"),
      Roles.Permission("catalogue.read")
    ),
    researcher -> Vector(Roles.Permission("research.read"), Roles.Permission("library.read")),
    Roles.anonymousRole -> Vector(Roles.Permission("instance.read"))
  )

  def clock: Clock = Clock.fixed(Instant.parse("2026-12-05T10:15:30Z"), ZoneOffset.UTC)

  def volumes: Inspector.Volumes = Inspector.Volumes.fixed(
    Measurement.Volume(
      Measurement.Volume.Id("fixture-disk"),
      Measurement.Bytes(1000000000000L),
      Measurement.Bytes(100000000000L)
    )
  )

  def runTokenSeed: Long = 31L

  def passages: Passages.Limits =
    Passages.Limits(
      shown = Passages.Count(10),
      maxShown = Passages.Count(50),
      context = Body.Length(600),
      maxContext = Body.Length(3000),
      maxMatches = Passages.Count(10000),
      time = Passages.Millis(2000L)
    )

  def origin: Id[Origin] = Id.v7[Origin](Instant.parse("2026-12-05T10:00:00Z"), Id.Random(high = 1L, low = 2L))

  def recording: Recording =
    Recording(
      dir = Root("logs"),
      retention =
        Retention(ordinary = Retention.Days(30), problems = Retention.Days(90), largest = Retention.Bytes(1073741824L)),
      queue = Recording.Queue(1000),
      batch = Recording.Batch(500),
      flush = Recording.Flush(200),
      backlog = Recording.Backlog(1000),
      pruneEvery = Retention.Minutes(60),
      counted = Recording.Counted("/api/health")
    )

  def log: ServerLog =
    val ids = Ids(clock, Random(37))
    val journal = JournalFiles(Files.inMemory(Location.Logs))
    val service = LogService.InMemory(SharedState(LogService.State.empty), journal, clock, ids)
    val inbox = LogInbox(recording, clock, ids)
    ServerLog(
      service,
      LogWriter(inbox, service, journal, recording, clock),
      inbox,
      Tracing(ids),
      recording,
      clock,
      logPages
    )

  def logPages: Query.Limits = Query.Limits(standard = Query.Limit(100), most = Query.Limit(1000))

  def site: BookmarkService.Site =
    BookmarkService.Site(clock = clock, ids = Ids(clock, Random(17)), origin = origin, referables = Referables.none)
