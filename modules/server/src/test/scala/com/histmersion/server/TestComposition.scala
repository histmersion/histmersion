package com.histmersion
package server

import com.histmersion.domain.library.stored.StoredIngest
import com.histmersion.util.http.Response
import com.histmersion.api.catalogue.periods.PeriodsOperations
import com.histmersion.api.kernel.BuildId
import com.histmersion.api.settings.instance.{About, Info}
import com.histmersion.config.settings.{LayeredSettings, Layers, ReferenceConf, Ui}
import com.histmersion.config.library.IngestConfig
import com.histmersion.domain.catalogue.gazetteer.{
  CatalogueJobs,
  Gazetteer,
  GazetteerControllers,
  GazetteerService,
  Geocode,
  StorageGazetteerFiles
}
import com.histmersion.domain.catalogue.periods.{HistoricalPeriod, PeriodoDataset, PeriodService, PeriodsSources}
import com.histmersion.domain.catalogue.places.{CatalogueState, PlacesControllers, PlaceService}
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.domain.kernel.entity.Id
import com.histmersion.domain.kernel.paging.Paging
import com.histmersion.domain.kernel.time.Year
import com.histmersion.domain.library.ingest.{Converter, Ingest, Originals, StoredOriginals, Worker}
import com.histmersion.domain.library.LibraryState
import com.histmersion.domain.library.citations.{Articles, CitationService, Cited}
import com.histmersion.domain.library.findings.FindingService
import com.histmersion.domain.library.notes.stored.NoteYaml
import com.histmersion.domain.library.sources.{ArticleMentions, Body, Passages, Source, SourceService}
import com.histmersion.domain.personal.{
  Bookmark,
  BookmarkService,
  Note,
  NoteService,
  Personal,
  ReadingService,
  ReadMark,
  Target
}
import com.histmersion.domain.research.articles.{ArticleService, ResearchState}
import com.histmersion.kernel.Secret
import com.histmersion.operations.registry.Mcp
import com.histmersion.util.database.Schema
import com.histmersion.util.basemap.{
  Basemap,
  BasemapService,
  HttpBasemapFetch,
  PmTiles,
  RasterTerrainSampler,
  StorageBasemapStore,
  TerrainSampler
}
import com.histmersion.util.http.{Http, HttpProblem, Url}
import com.histmersion.util.identity.{Ids, Origin, Record, RecordService, Referables, Reference}
import com.histmersion.util.jobs.{Job, JobService}
import com.histmersion.config.data.DataConfig
import com.histmersion.util.data.credits.Credits
import com.histmersion.util.plugins.Grants
import com.histmersion.util.storage.{Content, Files, Key, Location}
import com.histmersion.util.nonempty.NonEmptyVector
import com.histmersion.util.runtime.{Graph, Live}
import com.histmersion.util.ocr.ConverterSupervisor
import com.histmersion.util.plugins.PluginSet
import com.histmersion.domain.library.acquisition.{
  Attempt,
  AttemptService,
  CandidateService,
  CoreQuota,
  UpstreamQuotaService,
  Verdict,
  WorklistService
}
import com.histmersion.plugin.api.UpstreamBudget
import com.histmersion.util.settings.{Access, Reload, Restarter, Roles, SettingsFile}
import java.time.{Clock, Duration, Instant, ZoneOffset}
import org.ekrich.config.ConfigFactory
import java.util.Random
import java.util.concurrent.atomic.AtomicReference

final case class TestComposition(
    reference: String,
    trusted: Vector[Access.Network],
    trustedAs: Roles.Name,
    keyed: TestComposition.Keyed = TestComposition.Keyed(Vector.empty, None),
    mcpLimits: Mcp.Limits = TestComposition.mcpLimits,
    ingestItems: Ingest.Queue.Items = TestComposition.noItems,
    articles: ArticleService = ArticleService.InMemory(AtomicReference(ResearchState.empty)),
    plugins: Live[PluginSet] = Live.fixed(PluginSet.empty),
    jobService: Option[JobService] = None
):
  val library: AtomicReference[LibraryState] = AtomicReference(LibraryState.empty)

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
      basemapSite: BasemapService.Site = TestComposition.basemapSite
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
      basemapSite = basemapSite
    )

  def converting(converter: Converter): Composition^ = memory(converter)

  def supervising(supervisor: ConverterSupervisor): Composition^ = memory(TestComposition.noConverter, supervisor)

  private def memory(
      converter: Converter,
      supervisor: ConverterSupervisor = ConverterSupervisor.none,
      places: PlaceService = PlaceService.InMemory(AtomicReference(CatalogueState.empty)),
      placesLimits: PlacesControllers.Limits = TestComposition.placesLimits,
      periods: PeriodService = PeriodService.InMemory(AtomicReference(PeriodService.State(Vector.empty, Map.empty))),
      periodsSources: PeriodsSources = TestComposition.noPeriodsSources,
      gazetteer: GazetteerService = TestComposition.gazetteer,
      gazetteerFiles: Gazetteer.Files^ = TestComposition.gazetteerFiles,
      gazetteerLimits: GazetteerControllers.Limits = TestComposition.gazetteerLimits,
      gazetteerSettings: CatalogueJobs.Settings = TestComposition.gazetteerSettings,
      basemap: BasemapService = TestComposition.basemap,
      basemapSite: BasemapService.Site = TestComposition.basemapSite
  ): Composition^ =
    val originals =
      StoredOriginals(originals = Files.inMemory(Location.IngestOriginals), acquired = Files.inMemory(Location.Spool))
    val sources = SourceService.InMemory(
      library,
      SourceService.Site(
        clock = TestComposition.clock,
        passages = TestComposition.passages,
        fullText = Body.Length(60000),
        chunk = Body.Length(4000),
        mentions = ArticleMentions.none,
        ids = Ids(TestComposition.clock, Random(7)),
        origin = TestComposition.origin
      )
    )
    serving(
      sources = sources,
      findings = FindingService.InMemory(library, sources),
      citations = CitationService.InMemory(
        library,
        CitationService.Site(
          sources = sources,
          articles = Articles.none,
          depth = Cited.Graph.Depth(2),
          deepest = Cited.Graph.Depth(4)
        )
      ),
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
      basemapSite = basemapSite
    )

  def serving(
      sources: SourceService,
      findings: FindingService,
      citations: CitationService,
      originals: Originals = StoredOriginals(
        originals = Files.inMemory(Location.IngestOriginals),
        acquired = Files.inMemory(Location.Spool)
      ),
      items: Ingest.Queue.Items = TestComposition.noItems,
      converter: Converter = TestComposition.noConverter,
      supervisor: ConverterSupervisor = ConverterSupervisor.none,
      places: PlaceService = PlaceService.InMemory(AtomicReference(CatalogueState.empty)),
      placesLimits: PlacesControllers.Limits = TestComposition.placesLimits,
      periods: PeriodService = PeriodService.InMemory(AtomicReference(PeriodService.State(Vector.empty, Map.empty))),
      periodsSources: PeriodsSources = TestComposition.noPeriodsSources,
      gazetteer: GazetteerService = TestComposition.gazetteer,
      gazetteerFiles: Gazetteer.Files^ = TestComposition.gazetteerFiles,
      gazetteerLimits: GazetteerControllers.Limits = TestComposition.gazetteerLimits,
      gazetteerSettings: CatalogueJobs.Settings = TestComposition.gazetteerSettings,
      basemap: BasemapService = TestComposition.basemap,
      basemapSite: BasemapService.Site = TestComposition.basemapSite
  ): Composition^ =
    val layers = Layers
      .of(reference, Layers.UserFile.none, Map.empty)
      .fold(problem => throw AssertionError(problem.toString), identity)
    val ingest =
      IngestConfig
        .settings(layers.resolved.withFallback(ConfigFactory.parseString(LibraryOracleServer.bundled)).resolve())
        .fold(problem => throw AssertionError(problem.toString), identity)
    val file = SettingsFile.InMemory(AtomicReference(None))
    val creditConfig = DataConfig
      .settings(
        layers.resolved.withFallback(ConfigFactory.parseString(LibraryOracleServer.bundled)).resolve()
      )
      .fold(problem => throw AssertionError(problem.toString), identity)
    val settings = LayeredSettings(layers, ReferenceConf.of(reference).catalogue, file)
    val jobs = jobService.getOrElse(
      JobService.InMemory(
        AtomicReference(Map.empty[Id[Job], Job]),
        TestComposition.clock,
        Ids(TestComposition.clock, Random(5))
      )
    )
    val queued = Ingest.Queue(sources, originals, jobs, items, ingest.limits.uploadBytes, details = StoredIngest)
    val queue = Worker(queued, sources, originals, jobs, converter)
    val owners = PersonalOwners
      .of(sources, articles, RecordService.InMemory(AtomicReference(Record.Fates.none)))
      .fold(problems => throw AssertionError(problems.toString), identity)
    val worklist = WorklistService.InMemory(AtomicReference(WorklistService.State.empty), TestComposition.clock)
    Composition(
      settings = settings,
      access = Access(
        trusted = trusted,
        authenticated = keyed.networks,
        refused = Vector.empty,
        proxies = Vector.empty,
        hosts = Vector.empty,
        origins = Vector.empty,
        key = keyed.key
      ),
      roles = Roles
        .of(TestComposition.roles, trustedAs, ServerPolicy.known)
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
      ui = bundledUi,
      webBuild = TestComposition.build,
      sessions = TestComposition.sessions,
      articles = articles,
      bookmarks = BookmarkService.InMemory(
        AtomicReference(Map.empty[Id[Bookmark], Bookmark]),
        BookmarkService.Site(
          TestComposition.clock,
          Ids(TestComposition.clock, Random(17)),
          TestComposition.origin,
          owners.referables
        )
      ),
      notes = NoteService.InMemory(
        AtomicReference(Map.empty[Id[Note], Note]),
        NoteService.Site(
          clock = TestComposition.clock,
          ids = Ids(TestComposition.clock, Random(23)),
          origin = TestComposition.origin,
          referables = owners.referables
        )
      ),
      reading = ReadingService.InMemory(
        AtomicReference(Map.empty[(Personal.Owner, Reference.Kind, Target.Key), ReadMark]),
        ReadingService.Site(
          clock = TestComposition.clock,
          ids = Ids(TestComposition.clock, Random(29)),
          origin = TestComposition.origin,
          referables = owners.referables,
          readables = owners.readables
        )
      ),
      periods = periods,
      periodsSources = periodsSources,
      periodsBounds = TestComposition.periodsBounds,
      places = places,
      placesLimits = placesLimits,
      gazetteer = gazetteer,
      gazetteerFiles = gazetteerFiles,
      gazetteerLimits = gazetteerLimits,
      gazetteerSettings = gazetteerSettings,
      basemap = basemap,
      basemapSite = basemapSite,
      credits = Credits(creditConfig.credits.map(_.defined)),
      clock = TestComposition.clock,
      listLimit = Live.fixed(Paging.Size(200)),
      noteLength = Live.fixed(Note.Length(50000)),
      mcpLimits = Live.fixed(mcpLimits),
      sources = sources,
      originals = originals,
      ingestQueue = queue,
      uploadLimit = ingest.limits.uploadBytes,
      findings = findings,
      citations = citations,
      sourceNotes = NoteYaml(),
      doiResolver = Source.Doi.Resolver("https://doi.org/"),
      reloading = Reloading(Graph[Layers, Http^{}](layers, TestComposition.clock), settings, Reload.Drain(0L))(using
        TestComposition.offline
      ),
      restarter = Restarter.manual,
      converterSupervisor = supervisor,
      plugins = plugins,
      upstreamQuotas =
        UpstreamQuotaService.InMemory(AtomicReference(Option.empty[CoreQuota.State]), TestComposition.clock),
      upstreamBudgets = UpstreamBudget.Lender.withheld,
      worklist = worklist,
      candidates = CandidateService.InMemory(AtomicReference(CandidateService.State.empty), TestComposition.clock),
      attempts = AttemptService.InMemory(AtomicReference(Map.empty), worklist),
      acquisitionClock = TestComposition.clock,
      verdictSettings = Live.fixed(
        Verdict.Settings(
          every = Duration.ofDays(7L),
          retry = Duration.ofHours(6L),
          giveUpChecks = Verdict.Failures(5),
          giveUpAfter = Duration.ofDays(14L)
        )
      ),
      acquisitionGeneration = Live.fixed(Some(Attempt.Generation("fixture"))),
      candidateLimits = Live.fixed(CandidateService.Limits(defaultSize = Paging.Size(20), maximum = Paging.Size(500)))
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
  def noConverter: Converter = new Converter:
    def convert(original: Originals.Download, quality: Converter.Quality): Either[Problems, Converter.Document] =
      Left(NonEmptyVector.one(Converter.Problem.Refused))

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

  def periodsBounds: PeriodoDataset.Bounds =
    PeriodoDataset.Bounds(minYear = Year(-3000000L), maxYear = Year(2100L))

  def offline: Http = Http.scripted(request => Left(NonEmptyVector.one(HttpProblem.Malformed(request.url))))

  def mcpLimits: Mcp.Limits = Mcp.Limits(Mcp.ResultMaxChars(100000), Mcp.ArgumentsMaxChars(67108864))

  def gazetteer: GazetteerService =
    GazetteerService.InMemory(
      AtomicReference(CatalogueState.empty),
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

  def build: BuildId = BuildId("0123456789abcdef0123456789abcdef")

  def sessions: SessionKey =
    SessionKey(SessionKey.Material.of("a test's session secret"), () => SessionKey.Material.of("a nonce"))

  def roles: Map[Roles.Name, Vector[Roles.Permission]] = Map(
    owner -> Vector(Roles.Permission.every),
    reader -> Vector(
      Roles.Permission("instance.read"),
      Roles.Permission("settings.read"),
      Roles.Permission("catalogue.read")
    ),
    Roles.anonymousRole -> Vector(Roles.Permission("instance.read"))
  )

  def clock: Clock = Clock.fixed(Instant.parse("2026-12-05T10:15:30Z"), ZoneOffset.UTC)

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

  def site: BookmarkService.Site =
    BookmarkService.Site(clock = clock, ids = Ids(clock, Random(17)), origin = origin, referables = Referables.none)
