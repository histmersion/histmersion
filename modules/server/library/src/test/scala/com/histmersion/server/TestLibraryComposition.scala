package com.histmersion
package server

import config.library.{
  CandidateSweepConfig,
  CoreBudgetConfig,
  DiscoveryConfig,
  IngestConfig,
  LibraryConfig,
  OpenWorkConfig,
  RecheckConfig
}
import config.settings.{LayeredSettings, Layers, ReferenceConf}
import domain.automation.agents.{AgentStateService, RunTokens, Scratch, ToolResultCap}
import domain.automation.agents.generation.AgentGeneration
import domain.automation.goals.{GoalRecordService, GoalService}
import domain.automation.subjects.{SubjectService, SubjectState}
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
import domain.catalogue.places.{
  CatalogueState,
  FindingPlaces,
  PictureCatalogueService,
  Place,
  PlaceCheckService,
  PlacesControllers,
  PlaceScopeService,
  PlaceService
}
import domain.catalogue.places.refinement.Service as RefinementService
import domain.catalogue.places.stored.SiteTypeDecoder
import domain.kernel.entity.Id
import domain.kernel.paging.Paging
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
  ArticleMentions,
  AttestationSourceReferrer,
  Body,
  EventSourceReferrer,
  MediaReferrer,
  Source,
  SourceService
}
import domain.library.stored.StoredIngest
import domain.media.assets.{
  AssetService,
  CardService,
  LicenceCheck,
  MediaMapLayer,
  NewFigure,
  PictureMapProjection,
  PictureService,
  ReadService
}
import domain.media.covers.{CoverCandidates, CoverService}
import domain.media.figures.{FigureService, IllustrationService}
import domain.media.links.{AssetLinkService, LinkAliases}
import operations.registry.{Admission, Answers, Mcp}
import util.basemap.BasemapService
import util.data.exchange.Carried
import util.data.registry.Registry as DataRegistry
import util.data.storage.StorageReports
import util.database.{PhysicalStats, Savepoints, Schema, SharedMemory, SharedState, SharedTransactor}
import util.http.Http
import util.identity.Ids
import util.jobs.{Job, JobService}
import util.ocr.ConverterSupervisor
import util.plugins.{PluginSet, RelinkRecord}
import util.runtime.{Graph, Live}
import util.settings.{Access, Roles, SettingsFile}
import util.storage.{Files, Location, Root}

import org.ekrich.config.{Config, ConfigFactory}

import java.time.{Clock, Duration}
import java.util.Random

object TestLibraryComposition:
  def apply(
      reference: String,
      trusted: Vector[Access.Network],
      trustedAs: Roles.Name,
      answers: Answers = LibraryAnswers()
  ): LibraryComposition =
    Boot(reference, trusted, trustedAs, answers = answers).composition

  final case class Boot(
      reference: String,
      trusted: Vector[Access.Network],
      trustedAs: Roles.Name,
      keyed: TestUtilComposition.Keyed = TestUtilComposition.Keyed(Vector.empty, None),
      mcpLimits: Mcp.Limits = TestLibraryDefaults.mcpLimits,
      ingestItems: Ingest.Queue.Items = TestLibraryDefaults.noItems,
      mentions: ArticleMentions = ArticleMentions.none,
      articleTitles: Articles = Articles.none,
      subjects: SubjectService = SubjectService.InMemory(SharedState(SubjectState.empty)),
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
      answers: Answers = LibraryAnswers()
  ):
    val transactions: SharedMemory = SharedMemory()
    val library: SharedState[LibraryState] = transactions.cell(LibraryState.empty)
    val catalogue: SharedState[CatalogueState] = transactions.cell(CatalogueState.empty)
    val goals: TestAgentsComposition.Goals = TestAgentsComposition.Goals(transactions)
    val searchGoals: Search.Goals = GoalLinks(goals.service)

    def composition: LibraryComposition^ = memory(TestLibraryDefaults.noConverter)

    def composition(basemap: BasemapService, basemapSite: BasemapService.Site): LibraryComposition^ =
      memory(TestLibraryDefaults.noConverter, basemap = basemap, basemapSite = basemapSite)

    def composition(periods: PeriodService, periodsSources: PeriodsSources): LibraryComposition^ =
      memory(TestLibraryDefaults.noConverter, periods = periods, periodsSources = periodsSources)

    def composition(
        places: PlaceService,
        placesLimits: PlacesControllers.Limits,
        periods: PeriodService,
        periodsSources: PeriodsSources
    ): LibraryComposition^ =
      memory(
        TestLibraryDefaults.noConverter,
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
        basemap: BasemapService = TestLibraryDefaults.basemap,
        basemapSite: BasemapService.Site = TestLibraryDefaults.basemapSite,
        events: EventService = TestLibraryDefaults.events(catalogue),
        placeScope: PlaceScopeService = TestLibraryDefaults.placeScope(catalogue),
        eventsLimits: EventsControllers.Limits = TestLibraryDefaults.eventsLimits,
        attestations: AttestationService = TestLibraryDefaults.attestations(catalogue),
        eventLinks: EventLinkService = TestLibraryDefaults.eventLinks(catalogue),
        eventJobs: EventJobs^ = TestLibraryDefaults.eventJobs(catalogue),
        sourcesOverride: Option[SourceService] = None,
        searchOverride: Option[SearchService] = None
    ): LibraryComposition^ =
      memory(
        TestLibraryDefaults.noConverter,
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

    def converting(converter: Converter): LibraryComposition^ = memory(converter)

    def supervising(supervisor: ConverterSupervisor): LibraryComposition^ =
      memory(TestLibraryDefaults.noConverter, supervisor)

    private def memory(
        converter: Converter,
        supervisor: ConverterSupervisor = ConverterSupervisor.none,
        places: PlaceService = PlaceService.InMemory(
          catalogue,
          GeometryCodec(),
          GazetteerService.ToleranceKm(10.0),
          candidates = Place.Search.Candidates(200)
        ),
        placesLimits: PlacesControllers.Limits = TestLibraryDefaults.placesLimits,
        periods: PeriodService =
          PeriodService.InMemory(transactions.cell(PeriodService.State(Vector.empty, Map.empty))),
        periodsSources: PeriodsSources = TestLibraryDefaults.noPeriodsSources,
        gazetteer: GazetteerService = TestLibraryDefaults.gazetteer,
        gazetteerFiles: Gazetteer.Files^ = TestLibraryDefaults.gazetteerFiles,
        gazetteerLimits: GazetteerControllers.Limits = TestLibraryDefaults.gazetteerLimits,
        gazetteerSettings: CatalogueJobs.Settings = TestLibraryDefaults.gazetteerSettings,
        basemap: BasemapService = TestLibraryDefaults.basemap,
        basemapSite: BasemapService.Site = TestLibraryDefaults.basemapSite,
        events: EventService = TestLibraryDefaults.events(catalogue),
        placeScope: PlaceScopeService = TestLibraryDefaults.placeScope(catalogue),
        eventsLimits: EventsControllers.Limits = TestLibraryDefaults.eventsLimits,
        attestations: AttestationService = TestLibraryDefaults.attestations(catalogue),
        eventLinks: EventLinkService = TestLibraryDefaults.eventLinks(catalogue),
        eventJobs: EventJobs^ = TestLibraryDefaults.eventJobs(catalogue),
        sourcesOverride: Option[SourceService] = None,
        searchOverride: Option[SearchService] = None
    ): LibraryComposition^ =
      val clock: Clock = TestLibraryDefaults.clock
      val originals: Originals =
        StoredOriginals(originals = Files.inMemory(Location.IngestOriginals), acquired = Files.inMemory(Location.Spool))
      val sources: SourceService = sourcesOverride.fold(
        SourceService.InMemory(
          library,
          SourceService.Site(
            clock = clock,
            passages = TestLibraryDefaults.passages,
            fullText = Body.Length(60000),
            chunk = Body.Length(4000),
            mentions = mentions,
            ids = Ids(clock, Random(7)),
            origin = TestLibraryDefaults.origin
          ),
          referrers = Source.Referrer.Holding(
            Vector(
              MediaReferrer.InMemory(library, clock),
              AttestationSourceReferrer.Held(Attestation.SourceReferences.InMemory(catalogue)),
              EventSourceReferrer.Held(Event.SourceReferences.InMemory(catalogue))
            )
          ),
          placement = Some(FindingPlaces.InMemory(catalogue, GeometryCodec(), GazetteerService.ToleranceKm(10.0)))
        )
      )(identity)
      serving(
        sources = sources,
        storedConversion = Some(
          ConversionService.InMemory(
            transactions,
            sources,
            AssetService.InMemory(
              library,
              Source.Media(),
              AssetService.Site(clock, Ids(clock, Random(79)), TestLibraryDefaults.origin)
            )
          )
        ),
        search = searchOverride.fold(
          SearchService.InMemory(
            state = library,
            placed = transactions.cell(Vector.empty),
            site = SearchService.Site(
              places = TestLibraryDefaults.placeScope(catalogue),
              snippet = TestLibraryDefaults.searching.snippet.words,
              goals = searchGoals
            )
          )
        )(identity),
        findings = FindingService.InMemory(library, sources),
        citations = CitationService.InMemory(
          library,
          CitationService.Site(
            sources = sources,
            articles = articleTitles,
            depth = Cited.Graph.Depth(2),
            deepest = Cited.Graph.Depth(4)
          )
        ),
        sourceArticles = articleTitles,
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
        storedSourceChecks: Option[SourceChecks] = None,
        storedLicences: Option[LicenceCheck] = None,
        storedFindingChecks: Option[FindingCheckService] = None,
        storedPlaceChecks: Option[PlaceCheckService] = None,
        sourceArticles: Articles = Articles.none,
        query: QueryService = TestLibraryDefaults.query,
        search: SearchService = SearchService.InMemory(
          state = transactions.cell(LibraryState.empty),
          placed = transactions.cell(Vector.empty),
          site = SearchService.Site(
            places = TestLibraryDefaults.placeScope(catalogue),
            snippet = TestLibraryDefaults.searching.snippet.words,
            goals = searchGoals
          )
        ),
        corpus: Option[Root] = None,
        queues: QueueService = QueueService.InMemory(
          transactions.cell(Vector.empty),
          Carried.Site(
            TestLibraryDefaults.clock,
            Ids(TestLibraryDefaults.clock, Random(89)),
            TestLibraryDefaults.origin
          )
        ),
        goalService: GoalService = goals.service,
        goalRecords: GoalRecordService = goals.records,
        agentStates: AgentStateService =
          AgentStateService.InMemory(transactions.cell(Map.empty), TestLibraryDefaults.clock),
        agentStateLimits: Scratch.Limits = TestLibraryDefaults.scratchLimits,
        agentGeneration: AgentGeneration = TestLibraryDefaults.agentGeneration,
        agentHomes: Root = Root("target/agent-homes"),
        agentsAtStart: AgentGeneration.AtStart = AgentGeneration.AtStart.Leave,
        runTokens: RunTokens =
          RunTokens(TestLibraryDefaults.clock, Random(TestLibraryDefaults.runTokenSeed), SharedState(Vector.empty)),
        toolResultCaps: ToolResultCap = TestLibraryDefaults.toolResultCaps,
        originals: Originals = StoredOriginals(
          originals = Files.inMemory(Location.IngestOriginals),
          acquired = Files.inMemory(Location.Spool)
        ),
        items: Ingest.Queue.Items = TestLibraryDefaults.noItems,
        converter: Converter = TestLibraryDefaults.noConverter,
        supervisor: ConverterSupervisor = ConverterSupervisor.none,
        places: PlaceService = PlaceService.InMemory(
          catalogue,
          GeometryCodec(),
          GazetteerService.ToleranceKm(10.0),
          candidates = Place.Search.Candidates(200)
        ),
        placesLimits: PlacesControllers.Limits = TestLibraryDefaults.placesLimits,
        periods: PeriodService =
          PeriodService.InMemory(transactions.cell(PeriodService.State(Vector.empty, Map.empty))),
        periodsSources: PeriodsSources = TestLibraryDefaults.noPeriodsSources,
        gazetteer: GazetteerService = TestLibraryDefaults.gazetteer,
        gazetteerFiles: Gazetteer.Files^ = TestLibraryDefaults.gazetteerFiles,
        gazetteerLimits: GazetteerControllers.Limits = TestLibraryDefaults.gazetteerLimits,
        gazetteerSettings: CatalogueJobs.Settings = TestLibraryDefaults.gazetteerSettings,
        basemap: BasemapService = TestLibraryDefaults.basemap,
        basemapSite: BasemapService.Site = TestLibraryDefaults.basemapSite,
        events: EventService = TestLibraryDefaults.events(catalogue),
        placeScope: PlaceScopeService = TestLibraryDefaults.placeScope(catalogue),
        eventsLimits: EventsControllers.Limits = TestLibraryDefaults.eventsLimits,
        attestations: AttestationService = TestLibraryDefaults.attestations(catalogue),
        eventLinks: EventLinkService = TestLibraryDefaults.eventLinks(catalogue),
        eventJobs: EventJobs^ = TestLibraryDefaults.eventJobs(catalogue),
        log: ServerLog = TestLibraryDefaults.log
    ): LibraryComposition^ =
      val clock: Clock = TestLibraryDefaults.clock
      val layers: Layers = Layers
        .of(reference, Layers.UserFile.none, Map.empty)
        .fold(problem => throw AssertionError(problem.toString), identity)
      val bundledLayers: Config =
        layers.resolved.withFallback(ConfigFactory.parseString(TestLibraryDefaults.bundled)).resolve()
      val ingest =
        IngestConfig.settings(bundledLayers).fold(problem => throw AssertionError(problem.toString), identity)
      val settings: LayeredSettings = runtimeSettings.fold(
        LayeredSettings(
          layers,
          ReferenceConf.of(reference).catalogue,
          SettingsFile.InMemory(transactions.cell(None)),
          DeclaredPluginSettings(plugins, getClass.getClassLoader)
        )
      )(identity)
      val jobs: JobService = jobService.fold(
        JobService.InMemory(transactions.cell(Map.empty[Id[Job], Job]), clock, Ids(clock, Random(5)))
      )(identity)
      val queued = Ingest.Queue(sources, originals, jobs, items, ingest.limits.uploadBytes, details = StoredIngest)
      val worklist: WorklistService =
        acquireItems.fold(WorklistService.InMemory(transactions.cell(WorklistService.State.empty), clock))(identity)
      val queue: Worker =
        Worker(
          queued,
          sources,
          originals,
          jobs,
          converter,
          Fulfilment(sources, worklist),
          publication = storedConversion
        )
      val scholarlySettings =
        DiscoveryConfig.scholarly(bundledLayers).fold(problem => throw AssertionError(problem.toString), identity)
      val scholarly: Scholarly = HttpScholarly(upstreams, scholarlySettings)
      val assessed: AssessmentService = assessments.fold(
        AssessmentService.InMemory(transactions.cell(AssessmentService.State.empty), sources, clock)
      )(identity)
      val registry: DataRegistry = storageRegistry.getOrElse(
        DataRegistry.from(Vector.empty).fold(conflict => throw AssertionError(conflict.toString), identity)
      )
      val util: UtilComposition = TestUtilComposition.of(
        layers = layers,
        settings = settings,
        jobs = jobs,
        trusted = trusted,
        trustedAs = trustedAs,
        keyed = keyed,
        mcpLimits = mcpLimits,
        plugins = plugins,
        relinkRecord = relinkRecord,
        storageReports = TestUtilComposition.storageReports(registry, layers, dataRoots, discovery),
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
        answers = answers,
        requestAdmission = Admission.open
      )
      val agents: AgentsComposition = TestAgentsComposition.of(util, bundledLayers, transactions, goals)(
        compositionClock = compositionClock,
        subjects = subjects,
        contributed = contributed,
        queues = queues,
        goalService = goalService,
        goalRecords = goalRecords,
        agentStates = agentStates,
        agentStateLimits = agentStateLimits,
        agentGeneration = agentGeneration,
        agentsAtStart = agentsAtStart,
        runTokens = runTokens,
        toolResultCaps = toolResultCaps,
        decisionModes =
          OpenWorkConfig.read(bundledLayers).fold(error => throw IllegalArgumentException(error.toString), _.automatic)
      )
      val catalogueComposition: CatalogueComposition = TestCatalogueComposition.of(agents, transactions, catalogue)(
        compositionClock = compositionClock,
        places = places,
        placesLimits = placesLimits,
        periods = periods,
        periodsSources = periodsSources,
        gazetteer = gazetteer,
        gazetteerFiles = gazetteerFiles,
        gazetteerLimits = gazetteerLimits,
        gazetteerSettings = gazetteerSettings,
        events = events,
        placeScope = placeScope,
        eventsLimits = eventsLimits,
        attestations = attestations,
        eventLinks = eventLinks,
        eventJobs = eventJobs,
        siteTypes = siteTypes,
        mapTiles = Some(
          tileService.fold(
            MapTileService.InMemory(
              catalogue,
              MvtWriter(),
              Live.fixed(TestLibraryDefaults.tileSettings),
              events,
              GeometryCodec(),
              SiteTypeDecoder(),
              media = Some(MediaMapLayer.InMemory(library, Source.Media(), PictureMapProjection()))
            )
          )(identity)
        ),
        liveEvents = liveEvents,
        findingChecks = storedFindingChecks,
        placeChecks = storedPlaceChecks
      )
      val media: MediaComposition = TestMediaComposition.of(
        catalogueComposition,
        transactions,
        TestMediaComposition.State(
          library,
          Source.Media(),
          Source.LinkAliases(LinkAliases.Known[LibraryState](Map.empty, Map.empty)),
          Source.Media(),
          Source.Media()
        ),
        catalogue,
        bundledLayers
      )(
        compositionClock = compositionClock,
        illustrationSources = SourceIllustrations(sources),
        pageMaximum =
          LibraryConfig.settings(bundledLayers).fold(problem => throw AssertionError(problem.toString), _.maxPage),
        storedAssets = storedAssets,
        storedFigureLicences = storedFigureLicences,
        storedIllustrations = storedIllustrations,
        storedCovers = storedCovers,
        storedCards = storedCards,
        storedCoverCandidates = storedCoverCandidates,
        storedCoverThumbnails = storedCoverThumbnails,
        storedPictures = storedPictures,
        storedMedia = storedMedia,
        storedAssetLinks = storedAssetLinks,
        storedLicences = storedLicences
      )
      val generation: Fetching = fetching
      LibraryComposition(
        media = media,
        clock = compositionClock,
        mediaTransactions = storedMediaTransactions.fold(transactions)(identity),
        mediaImportTargets =
          ImportCatalogue(transactions, PictureCatalogueService.InMemory(catalogue, GeometryCodec()), findings),
        sources = sources,
        originals = originals,
        search = search,
        sourcePlaces = SourcePlacesService.InMemory(transactions.cell(Vector.empty)),
        searchLimits = TestLibraryDefaults.searching,
        timeline =
          LibraryConfig.timeline(bundledLayers).fold(problem => throw AssertionError(problem.toString), identity),
        query = query,
        ingestQueue = queue,
        uploadLimit = ingest.limits.uploadBytes,
        findings = findings,
        citations = citations,
        sourceArticles = sourceArticles,
        sourceNotes = NoteYaml(),
        doiResolver = Source.Doi.Resolver("https://doi.org/"),
        upstreamQuotas = quotaStore.fold(
          UpstreamQuotaService.InMemory(transactions.cell(Option.empty[CoreQuota.State]), clock)
        )(identity),
        coreLimits = Live.fixed(
          CoreBudgetConfig
            .settings(bundledLayers)
            .fold(error => throw IllegalArgumentException(error.toString), _.limits)
        ),
        worklist = worklist,
        candidates = candidateStore.fold(
          CandidateService.InMemory(transactions.cell(CandidateService.State.empty), clock)
        )(identity),
        attempts = acquireAttempts.fold(AttemptService.InMemory(transactions.cell(Map.empty), worklist))(identity),
        acquisitionClock = clock,
        verdictSettings = Live.fixed(
          Verdict.Settings(
            every = Duration.ofDays(7L),
            retry = Duration.ofHours(6L),
            giveUpChecks = Verdict.Failures(5),
            giveUpAfter = Duration.ofDays(14L)
          )
        ),
        acquisitionGeneration = new Live[Option[Attempt.Generation]]:
          def current: Option[Attempt.Generation] = Some(generation.generation)
        ,
        recheckSettings = Live.fixed(
          Recheck.Settings(perPass = Recheck.Count(3), perDay = Recheck.Count(40), kept = Attempt.Kept(20))
        ),
        recheckSchedule = Live.fixed(
          RecheckConfig.schedule(bundledLayers).fold(error => throw IllegalArgumentException(error.toString), identity)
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
        sourceChecks = storedSourceChecks.fold(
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
        )(identity)
      )
