package com.histmersion
package server

import api.catalogue.periods.PeriodsOperations
import config.catalogue.{EventsConfig, PlacesConfig}
import config.settings.{Layers, Ui}
import domain.catalogue.events.{CatalogueStanding, Event, EventJobs, EventsControllers, EventService, GeometryCodec}
import domain.catalogue.events.EventImportService
import domain.catalogue.evidence.{AttestationService, EventLinkService, EventMatcher}
import domain.catalogue.evidence.passages.Passage
import domain.catalogue.maptiles.{MapTileService, MvtWriter, TileCoord, TileGrid}
import domain.catalogue.gazetteer.{
  CatalogueJobs,
  FindingCheck,
  Gazetteer,
  GazetteerControllers,
  GazetteerService,
  Geocode
}
import domain.catalogue.gazetteer.StorageGazetteerFiles
import domain.catalogue.periods.{HistoricalPeriod, PeriodoDataset, PeriodsSources}
import domain.catalogue.places.{CatalogueState, Place, PlaceCheckService, PlacesControllers, PlaceScopeService}
import domain.kernel.contribution.PluginContribution
import domain.kernel.entity.Id
import domain.kernel.paging.Paging
import domain.kernel.principal.Principal
import domain.kernel.time.Year
import operations.grant.{Authorizer, Grant}
import util.database.SharedState
import util.identity.Ids
import util.jobs.{Job, JobService}
import util.nonempty.NonEmptyVector
import util.plugins.Grants
import util.runtime.Live
import util.storage.{Content, Files, Key, Location}

import java.util.Random

trait TestCatalogueDefaults extends TestAgentDefaults:
  def bundledEvents: EventsConfig =
    Layers
      .of(bundled, Layers.UserFile.none, Map.empty)
      .left
      .map(_.toString)
      .flatMap(layers => EventsConfig.settings(layers.resolved).left.map(_.toString))
      .fold(problem => throw AssertionError(problem), identity)

  def proximity: EventService.Proximity =
    EventService.Proximity(
      linksKm = EventService.Tolerance.Km(150.0),
      linksYears = EventService.Tolerance.Years(100L),
      findingsLimit = EventService.Limit(12),
      leadsKm = EventService.Tolerance.Km(300.0),
      leadsYears = EventService.Tolerance.Years(100L)
    )

  def events(state: SharedState[CatalogueState]): EventService =
    EventService.InMemory(
      state,
      geometry = GeometryCodec(),
      proximity = proximity,
      clock = clock,
      ids = Ids(clock, Random(61)),
      catalogues = EventComponents.catalogueInfos(bundledEvents)
    )

  def placeScope(state: SharedState[CatalogueState]): PlaceScopeService =
    PlaceScopeService.InMemory(state)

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

  def periodsBounds: PeriodoDataset.Bounds =
    PeriodoDataset.Bounds(minYear = Year(-3000000L), maxYear = Year(2100L))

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
      passageTimeoutMs = Passage.Source.Search.TimeoutMs(2000L)
    )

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

  def tileSettings: MapTileService.Settings =
    MapTileService.Settings(
      grid = TileGrid(
        maximum = TileCoord.Zoom(11),
        points = TileGrid.MaxPoints(600),
        pixels = TileGrid.CellPixels(32),
        extent = MvtWriter().extent
      ),
      cacheBytes = MapTileService.CacheBytes(67108864L),
      keptZoom = TileCoord.Zoom(7),
      modernFrom = Year(1500L)
    )

  def eventsLimits: EventsControllers.Limits =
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
      pageSize = EventsControllers.Limits.PageSize.lift.carried(Paging.Size(20)),
      correctionsPageSize = EventsControllers.Limits.PageSize.lift.carried(conf.correctionsLimit),
      maxPage = EventsControllers.Limits.MaxPage.lift.carried(Paging.Size(500)),
      fullSetMax = EventsControllers.Limits.FullSetMax.lift.carried(conf.fullSetMax),
      citingArticles = EventsControllers.Limits.CitingArticles.lift.carried(conf.citingArticles),
      mapLimit = EventsControllers.Limits.MapLimit.lift.carried(ui.events.mapLimit),
      outlineTolerance = EventsControllers.Limits.OutlineTolerance.lift.carried(ui.events.outlineToleranceDeg),
      leadsKm = EventsControllers.Limits.LeadsKm.lift.carried(conf.leads.km),
      leadsYears = EventsControllers.Limits.LeadsYears.lift.carried(conf.leads.years),
      nearby = EventComponents.nearby(conf)
    )

  def noPeriodsSources: PeriodsSources =
    PeriodsSources(
      seedDocument = () => Right(PeriodsOperations.DatasetBody("""{"authorities":{}}""")),
      download = _ => Left(NonEmptyVector.one(HistoricalPeriod.Problem.UnknownSource)),
      collections = Vector.empty
    )

  def attestations(state: SharedState[CatalogueState]): AttestationService =
    AttestationService.InMemory(state)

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

  def placesLimits: PlacesControllers.Limits = PlacesControllers.Limits(
    search = PlacesControllers.Limits.Search(20),
    children = PlacesControllers.Limits.Children(200),
    tree = PlacesControllers.Limits.Tree(500),
    treeDepth = PlacesControllers.Limits.TreeDepth(6),
    geoMax = PlacesControllers.Limits.GeoMax(2000),
    maxPage = PlacesControllers.Limits.MaxPage(500)
  )

object TestCatalogueDefaults extends TestCatalogueDefaults
