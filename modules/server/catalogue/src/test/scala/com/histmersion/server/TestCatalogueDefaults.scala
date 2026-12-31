package com.histmersion
package server

import config.catalogue.EventsConfig
import config.settings.Layers
import domain.catalogue.events.{CatalogueStanding, Event, EventJobs, EventService, GeometryCodec}
import domain.catalogue.events.EventImportService
import domain.catalogue.evidence.EventLinkService
import domain.catalogue.gazetteer.{CatalogueJobs, Gazetteer, GazetteerControllers, GazetteerService}
import domain.catalogue.gazetteer.StorageGazetteerFiles
import domain.catalogue.periods.PeriodoDataset
import domain.catalogue.places.{CatalogueState, PlaceScopeService}
import domain.kernel.contribution.PluginContribution
import domain.kernel.entity.Id
import domain.kernel.principal.Principal
import domain.kernel.time.Year
import operations.grant.{Authorizer, Grant}
import util.database.SharedState
import util.identity.Ids
import util.jobs.{Job, JobService}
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

object TestCatalogueDefaults extends TestCatalogueDefaults
