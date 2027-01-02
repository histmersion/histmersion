package com.histmersion
package server

import config.automation.{ApprovalConfig, FocusConfig, ManagersConfig, SchedulerConfig}
import config.data.LintConfig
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
import config.research.ResearchConfig
import config.settings.{LayeredSettings, Layers, ReferenceConf}
import domain.automation.activity.Timeline
import domain.automation.agents.{AgentStateService, RunTokens, Scratch, ToolName, ToolResultCap}
import domain.automation.agents.generation.AgentGeneration
import domain.automation.approvals.{ApprovalService, StoredProposals}
import domain.automation.focus.FocusService
import domain.automation.goals.{GoalControllers, GoalRecordService, GoalReferable, GoalService, GoalsFile}
import domain.automation.managers.{ManagerService, ManagerState, ScheduleService}
import domain.automation.scheduler.SchedulerService
import domain.automation.subjects.{SubjectService, SubjectState}
import domain.automation.workflows.{ApprovalEffect, ManagerKindDefinition, ObjectiveProgress}
import domain.automation.worklists.QueueService
import domain.catalogue.events.{Event, EventJobs, EventsControllers, EventService, GeometryCodec}
import domain.catalogue.evidence.{Attestation, AttestationService, EventLinkService}
import domain.catalogue.gazetteer.{
  CatalogueJobs,
  FindingCheckService,
  Gazetteer,
  GazetteerControllers,
  GazetteerService
}
import domain.catalogue.maptiles.{MapTileService, MvtWriter}
import domain.catalogue.periods.{PeriodService, PeriodsSources}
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
import domain.kernel.entity.Id
import domain.kernel.paging.Paging
import domain.kernel.problem.Problems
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
import domain.library.checks.CheckService as SourceChecks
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
import operations.registry.Mcp
import server.views.{ArticleMentioning, ArticleReadable, ArticleReferable, ArticleTitles, PictureReferable}
import util.basemap.BasemapService
import util.data.exchange.Carried
import util.data.storage.StorageReports
import util.database.{PhysicalStats, Savepoints, Schema, SharedMemory, SharedState, SharedTransactor}
import util.http.Http
import util.identity.{IdentityExchange, Ids, Record, RecordService, Reference}
import util.jobs.{Job, JobService}
import util.nonempty.NonEmptyVector
import util.ocr.ConverterSupervisor
import util.plugins.PluginSet
import util.plugins.RelinkRecord
import util.runtime.{Graph, Live}
import util.settings.{Access, Roles, SettingsFile}
import util.storage.{Files, Location, Root}

import org.ekrich.config.ConfigFactory

import java.time.{Clock, Duration}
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

  def converting(converter: Converter): Composition^ = memory(converter)

  def supervising(supervisor: ConverterSupervisor): Composition^ = memory(TestComposition.noConverter, supervisor)

  private def memory(
      converter: Converter,
      supervisor: ConverterSupervisor = ConverterSupervisor.none,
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
      supervisor = supervisor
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
      case None        => TestDataDefaults.backups
    val maintenance: MaintenanceWiring^ = maintenanceWiring match
      case Some(found) => found
      case None        => TestDataDefaults.maintenance(sources, backups)
    val bundles: BundleWiring^ = bundleWiring match
      case Some(found) => found
      case None        => TestDataDefaults.bundles(bundledLayers, backups)
    lazy val composition: Composition = Composition(
      dataPart = DataComposition(
        researching = ResearchComposition(
          library = LibraryComposition(
            media = MediaComposition(
              catalogue = CatalogueComposition(
                agents = AgentsComposition(
                  contributed = new AgentsComposition.Contributed:
                    def approvalEffects: Vector[ApprovalEffect.Transactional] = composition.approvalEffects
                    def managerKinds: Vector[ManagerKindDefinition] = composition.managerKinds
                    def objectives: Vector[ObjectiveProgress] = composition.objectives
                    def offered: Vector[ToolName] = composition.offered
                    def goalTitles: GoalsFile.Titles = composition.goalTitles
                    def goalLimits: GoalControllers.Limits = composition.goalLimits
                  ,
                  runs = RunsComposition(
                    util = TestUtilComposition.of(
                      layers = layers,
                      settings = settings,
                      jobs = jobs,
                      trusted = trusted,
                      trustedAs = trustedAs,
                      keyed = keyed,
                      mcpLimits = mcpLimits,
                      plugins = plugins,
                      relinkRecord = relinkRecord,
                      storageReports =
                        TestUtilComposition.storageReports(DataComposition.dataRegistry, layers, dataRoots, discovery),
                      physicalStats = physicalStats,
                      outbound = outbound,
                      livePageSize = livePageSize,
                      runtimeGraph = runtimeGraph,
                      compositionClock = compositionClock,
                      basemap = basemap,
                      basemapSite = basemapSite,
                      corpus = corpus,
                      agentHomes = agentHomes,
                      supervisor = supervisor,
                      log = log,
                      answers = ServerAnswers(),
                      requestAdmission = RequestAdmission(maintenance.admission)
                    ),
                    agentStates = agentStates,
                    approvals =
                      ApprovalService.InMemory(transactions, transactions.cell(Vector.empty), TestComposition.clock),
                    approvalProposals = StoredProposals(),
                    approvalSettings = Live.fixed(
                      ApprovalConfig
                        .read(
                          layers.resolved.withFallback(ConfigFactory.parseString(LibraryOracleServer.bundled)).resolve()
                        )
                        .fold(problem => throw AssertionError(problem.toString), _.settings)
                    ),
                    agentStateLimits = Live.fixed(agentStateLimits),
                    agentGeneration = Live.fixed(agentGeneration),
                    agentsAtStart = agentsAtStart,
                    runTokens = runTokens,
                    toolResultCaps = Live.fixed(toolResultCaps),
                    decisionModes = Live.fixed(
                      config.library.OpenWorkConfig
                        .read(bundledLayers)
                        .fold(error => throw IllegalArgumentException(error.toString), _.automatic)
                    )
                  ),
                  clock = compositionClock,
                  openWork = domain.automation.subjects.OpenWorkService
                    .InMemory(transactions.cell(domain.automation.subjects.OpenWork.Snapshot.empty)),
                  subjects = subjects,
                  activityLimits = Timeline.Limits(standard = Timeline.Limit(30), most = Timeline.Limit(500)),
                  queues = queues,
                  goals = goals,
                  goalRecords = goalRecords,
                  managerStore = Some(managers),
                  scheduleStore = Some(
                    ScheduleService
                      .InMemory(transactions.cell(Vector.empty), transactions, managers, TestComposition.clock)
                  ),
                  managersSettings = ManagersConfig
                    .settings(
                      layers.resolved.withFallback(ConfigFactory.parseString(LibraryOracleServer.bundled)).resolve()
                    )
                    .toOption,
                  focusStore = Some(
                    FocusService
                      .InMemory(transactions.cell(FocusService.State.empty), goals, queues, TestComposition.clock)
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
                    .settings(
                      layers.resolved.withFallback(ConfigFactory.parseString(LibraryOracleServer.bundled)).resolve()
                    )
                    .toOption
                ),
                clock = compositionClock,
                findingPlacements = FindingPlacements
                  .InMemory(catalogue, GeometryCodec(), Live.fixed(GazetteerService.ToleranceKm(10.0))),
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
                events = events,
                eventsLimits = eventsLimits,
                attestations = attestations,
                eventLinks = eventLinks,
                eventJobs = eventJobs,
                gazetteer = gazetteer,
                gazetteerFiles = gazetteerFiles,
                gazetteerLimits = gazetteerLimits,
                gazetteerSettings = gazetteerSettings,
                liveEvents = liveEvents,
                findingChecks = storedFindingChecks.getOrElse(
                  FindingCheckService.InMemory(catalogue, GeometryCodec(), TestComposition.findingCheckSettings)
                ),
                placeChecks = storedPlaceChecks.getOrElse(
                  PlaceCheckService.InMemory(catalogue, GeometryCodec(), TestComposition.placeCheckSettings)
                )
              ),
              clock = compositionClock,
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
              sourceDisplays =
                DisplayService.InMemory(library, Source.Media(), TargetFacts.Known[LibraryState](Map.empty)),
              openLibrary = OpenLibraryService.InMemory(
                transactions,
                AssetService.InMemory(library, Source.Media(), mediaSite),
                PictureService.InMemory(library, Source.Media(), TargetFacts.Known[LibraryState](Map.empty), mediaSite),
                DisplayService.InMemory(library, Source.Media(), TargetFacts.Known[LibraryState](Map.empty)),
                ImportService.InMemory(library, Source.Media(), TestComposition.clock)
              ),
              openLibrarySettings = Live.fixed(
                OpenLibraryConfig
                  .settings(bundledLayers)
                  .fold(problem => throw AssertionError(problem.toString), identity)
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
                    PictureService
                      .InMemory(library, Source.Media(), TargetFacts.Known[LibraryState](Map.empty), mediaSite)
                  ),
                  DisplayService.InMemory(library, Source.Media(), TargetFacts.Known[LibraryState](Map.empty)),
                  SourceIllustrations(sources)
                )
              ),
              illustrationRules = Live.fixed(
                IllustrationConfig
                  .settings(bundledLayers)
                  .fold(problem => throw AssertionError(problem.toString), identity)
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
                    PictureService
                      .InMemory(library, Source.Media(), TargetFacts.Known[LibraryState](Map.empty), mediaSite)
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
              licences = storedLicences.getOrElse(LicenceCheck.InMemory(library, Source.Media()))
            ),
            clock = compositionClock,
            mediaTransactions = storedMediaTransactions.getOrElse(transactions),
            mediaImportTargets =
              ImportCatalogue(transactions, PictureCatalogueService.InMemory(catalogue, GeometryCodec()), findings),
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
            findings = findings,
            citations = citations,
            sourceArticles = sourceArticles,
            sourceNotes = NoteYaml(),
            doiResolver = Source.Doi.Resolver("https://doi.org/"),
            upstreamQuotas = quotaStore.getOrElse(
              UpstreamQuotaService.InMemory(transactions.cell(Option.empty[CoreQuota.State]), TestComposition.clock)
            ),
            coreLimits = Live.fixed(
              config.library.CoreBudgetConfig
                .settings(bundledLayers)
                .fold(error => throw IllegalArgumentException(error.toString), _.limits)
            ),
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
            recheckSettings = Live.fixed(
              Recheck.Settings(perPass = Recheck.Count(3), perDay = Recheck.Count(40), kept = Attempt.Kept(20))
            ),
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
            candidateLimits =
              Live.fixed(CandidateService.Limits(defaultSize = Paging.Size(20), maximum = Paging.Size(500))),
            discovery = Discovery(
              sources,
              scholarly,
              assessed,
              DiscoveryConfig.settings(bundledLayers).fold(problem => throw AssertionError(problem.toString), identity)
            ),
            retractions = Retraction.Mirror(scholarly, assessed, scholarlySettings.retractions),
            fetching = fetching,
            acquirePolicy = Live.fixed(acquirePolicy),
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
            )
          ),
          clock = compositionClock,
          mediaTransactions = storedMediaTransactions.getOrElse(transactions),
          articles = articles,
          ledgers = ledgers,
          articleFollower = articleFollower,
          acquisitionClock = TestComposition.clock,
          research = ResearchConfig(
            coverageSources = Search.Selection.Most(1000),
            coverageReasonChars = Article.Rationale.Chars(500),
            articleVersions = Article.Version.Most(20),
            articleSummaryChars = Article.Summary.Chars(80)
          )
        ),
        clock = compositionClock,
        mediaTransactions = storedMediaTransactions.getOrElse(transactions),
        bundles = bundles,
        merges = TestDataDefaults.merges(bundledLayers, backups),
        maintenance = maintenance,
        backups = backups,
        lintLimit = Live.fixed(
          LintConfig.read(bundledLayers).fold(problem => throw AssertionError(problem.toString), identity)
        )
      ),
      clock = compositionClock,
      mediaTransactions = storedMediaTransactions.getOrElse(transactions),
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
      noteLength = Live.fixed(Note.Length(50000))
    )
    composition

object TestComposition extends TestResearchDefaults:
  export TestUtilComposition.{bundledPlugins, Keyed}
