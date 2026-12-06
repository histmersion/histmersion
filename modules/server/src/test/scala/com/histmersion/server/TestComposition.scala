package com.histmersion.server

import com.histmersion.api.catalogue.periods.PeriodsOperations
import com.histmersion.api.kernel.BuildId
import com.histmersion.api.settings.instance.{About, Info}
import com.histmersion.config.settings.{LayeredSettings, Layers, ReferenceConf, Ui}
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
import com.histmersion.domain.kernel.entity.Id
import com.histmersion.domain.kernel.paging.Paging
import com.histmersion.domain.kernel.time.Year
import com.histmersion.domain.personal.{Bookmark, BookmarkService, Note, NoteService, Referables}
import com.histmersion.kernel.Secret
import com.histmersion.operations.registry.Mcp
import com.histmersion.util.database.Schema
import com.histmersion.util.http.{Http, HttpProblem}
import com.histmersion.util.identity.{Ids, Origin}
import com.histmersion.util.jobs.{Job, JobService}
import com.histmersion.util.plugins.Grants
import com.histmersion.util.storage.{Content, Files, Key, Location}
import com.histmersion.util.nonempty.NonEmptyVector
import com.histmersion.util.runtime.{Graph, Live}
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
import java.util.Random
import java.util.concurrent.atomic.AtomicReference

final case class TestComposition(
    reference: String,
    trusted: Vector[Access.Network],
    trustedAs: Roles.Name,
    keyed: TestComposition.Keyed = TestComposition.Keyed(Vector.empty, None),
    mcpLimits: Mcp.Limits = TestComposition.mcpLimits,
    plugins: Live[PluginSet] = Live.fixed(PluginSet.empty)
):
  def composition: Composition^ = composition(
    PlaceService.InMemory(AtomicReference(CatalogueState.empty)),
    TestComposition.placesLimits,
    PeriodService.InMemory(AtomicReference(PeriodService.State(Vector.empty, Map.empty))),
    PeriodsSources(
      seedDocument = () => Right(PeriodsOperations.DatasetBody("""{"authorities":{}}""")),
      download = _ => Left(NonEmptyVector.one(HistoricalPeriod.Problem.UnknownSource)),
      collections = Vector.empty
    )
  )

  def composition(periods: PeriodService, periodsSources: PeriodsSources): Composition^ =
    composition(
      PlaceService.InMemory(AtomicReference(CatalogueState.empty)),
      TestComposition.placesLimits,
      periods,
      periodsSources
    )

  def composition(
      places: PlaceService,
      placesLimits: PlacesControllers.Limits,
      periods: PeriodService,
      periodsSources: PeriodsSources
  ): Composition^ =
    composition(
      places,
      placesLimits,
      periods,
      periodsSources,
      TestComposition.gazetteer,
      TestComposition.gazetteerFiles,
      TestComposition.gazetteerLimits,
      TestComposition.gazetteerSettings
    )

  def composition(
      places: PlaceService,
      placesLimits: PlacesControllers.Limits,
      periods: PeriodService,
      periodsSources: PeriodsSources,
      gazetteer: GazetteerService,
      gazetteerFiles: Gazetteer.Files^,
      gazetteerLimits: GazetteerControllers.Limits,
      gazetteerSettings: CatalogueJobs.Settings
  ): Composition^ =
    val layers = Layers
      .of(reference, Layers.UserFile.none, Map.empty)
      .fold(problem => throw AssertionError(problem.toString), identity)
    val file = SettingsFile.InMemory(AtomicReference(None))
    val settings = LayeredSettings(layers, ReferenceConf.of(reference).catalogue, file)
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
      jobs = JobService.InMemory(
        AtomicReference(Map.empty[Id[Job], Job]),
        TestComposition.clock,
        Ids(TestComposition.clock, Random(5))
      ),
      ui = bundledUi,
      webBuild = TestComposition.build,
      sessions = TestComposition.sessions,
      bookmarks = BookmarkService.InMemory(AtomicReference(Map.empty[Id[Bookmark], Bookmark]), TestComposition.site),
      notes = NoteService.InMemory(
        AtomicReference(Map.empty[Id[Note], Note]),
        NoteService.Site(
          clock = TestComposition.clock,
          ids = Ids(TestComposition.clock, Random(23)),
          origin = TestComposition.origin,
          referables = Referables.none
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
      clock = TestComposition.clock,
      listLimit = Live.fixed(Paging.Size(200)),
      mcpLimits = Live.fixed(mcpLimits),
      reloading = Reloading(Graph[Layers, Http^{}](layers, TestComposition.clock), settings, Reload.Drain(0L))(using
        TestComposition.offline
      ),
      restarter = Restarter.manual,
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
  final case class Keyed(networks: Vector[Access.Network], key: Option[Secret[Access.Written]])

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

  def origin: Id[Origin] = Id.v7[Origin](Instant.parse("2026-12-05T10:00:00Z"), Id.Random(high = 1L, low = 2L))

  def site: BookmarkService.Site =
    BookmarkService.Site(clock = clock, ids = Ids(clock, Random(17)), origin = origin, referables = Referables.none)
