package com.histmersion
package server

import domain.automation.subjects.{SubjectService, SubjectState}
import domain.catalogue.events.{EventJobs, EventsControllers, EventService, GeometryCodec}
import domain.catalogue.evidence.{AttestationService, EventLinkService}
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
  FindingPlacements,
  Place,
  PlaceCheckService,
  PlacesControllers,
  PlaceScopeService,
  PlaceService
}
import domain.catalogue.places.refinement.Service as RefinementService
import domain.catalogue.places.stored.SiteTypeDecoder
import operations.registry.Answers
import util.database.{SharedMemory, SharedState}
import util.runtime.Live
import util.settings.{Access, Roles}

import java.time.Clock

object TestCatalogueComposition:
  def apply(
      reference: String,
      trusted: Vector[Access.Network],
      trustedAs: Roles.Name,
      answers: Answers = CatalogueAnswers(),
      subjects: SubjectService = SubjectService.InMemory(SharedState(SubjectState.empty))
  ): CatalogueComposition =
    val transactions: SharedMemory = SharedMemory()
    val catalogue: SharedState[CatalogueState] = transactions.cell(CatalogueState.empty)
    of(
      TestAgentsComposition(reference, trusted, trustedAs, answers = answers, subjects = subjects),
      transactions,
      catalogue
    )()

  def of(agents: AgentsComposition, transactions: SharedMemory, catalogue: SharedState[CatalogueState])(
      compositionClock: Clock = TestCatalogueDefaults.clock,
      places: PlaceService = PlaceService.InMemory(
        catalogue,
        GeometryCodec(),
        GazetteerService.ToleranceKm(10.0),
        candidates = Place.Search.Candidates(200)
      ),
      placesLimits: PlacesControllers.Limits = TestCatalogueDefaults.placesLimits,
      periods: PeriodService = PeriodService.InMemory(transactions.cell(PeriodService.State(Vector.empty, Map.empty))),
      periodsSources: PeriodsSources = TestCatalogueDefaults.noPeriodsSources,
      gazetteer: GazetteerService = TestCatalogueDefaults.gazetteer,
      gazetteerFiles: Gazetteer.Files^ = TestCatalogueDefaults.gazetteerFiles,
      gazetteerLimits: GazetteerControllers.Limits = TestCatalogueDefaults.gazetteerLimits,
      gazetteerSettings: CatalogueJobs.Settings = TestCatalogueDefaults.gazetteerSettings,
      events: EventService = TestCatalogueDefaults.events(catalogue),
      placeScope: PlaceScopeService = TestCatalogueDefaults.placeScope(catalogue),
      eventsLimits: EventsControllers.Limits = TestCatalogueDefaults.eventsLimits,
      attestations: AttestationService = TestCatalogueDefaults.attestations(catalogue),
      eventLinks: EventLinkService = TestCatalogueDefaults.eventLinks(catalogue),
      eventJobs: EventJobs^ = TestCatalogueDefaults.eventJobs(catalogue),
      siteTypes: RefinementService = RefinementService.InMemory(SharedState(CatalogueState.empty)),
      mapTiles: Option[MapTileService] = None,
      liveEvents: Option[Live[EventComponents]] = None,
      findingChecks: Option[FindingCheckService] = None,
      placeChecks: Option[PlaceCheckService] = None
  ): CatalogueComposition =
    val tiles: MapTileService = mapTiles.fold(
      MapTileService.InMemory(
        catalogue,
        MvtWriter(),
        Live.fixed(TestCatalogueDefaults.tileSettings),
        events,
        GeometryCodec(),
        SiteTypeDecoder(),
        media = None
      )
    )(identity)
    CatalogueComposition(
      agents = agents,
      clock = compositionClock,
      findingPlacements =
        FindingPlacements.InMemory(catalogue, GeometryCodec(), Live.fixed(GazetteerService.ToleranceKm(10.0))),
      periods = periods,
      periodsSources = periodsSources,
      periodsBounds = TestCatalogueDefaults.periodsBounds,
      mapTiles = Live.fixed(tiles),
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
      findingChecks = findingChecks.fold(
        FindingCheckService.InMemory(catalogue, GeometryCodec(), TestCatalogueDefaults.findingCheckSettings)
      )(identity),
      placeChecks = placeChecks.fold(
        PlaceCheckService.InMemory(catalogue, GeometryCodec(), TestCatalogueDefaults.placeCheckSettings)
      )(identity)
    )
