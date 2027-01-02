package com.histmersion
package server

import domain.catalogue.events.{EventJobs, EventsControllers, EventService, EventsJobRunner}
import domain.catalogue.evidence.{AttestationService, EventLinkService}
import domain.catalogue.gazetteer.{
  CatalogueJobs,
  FindingCheckService,
  Gazetteer,
  GazetteerControllers,
  GazetteerService
}
import domain.catalogue.gazetteer.handlers.GazetteerHandlers
import domain.catalogue.maptiles.MapTileService
import domain.catalogue.periods.{PeriodoDataset, PeriodsControllers, PeriodService, PeriodsHandlers, PeriodsSources}
import domain.catalogue.places.{
  FindingPlacements,
  PlaceCheckService,
  PlacesControllers,
  PlaceScopeService,
  PlaceService
}
import domain.catalogue.places.refinement.Service
import util.runtime.Live
import util.runtime.Response as StreamResponse
import api.catalogue.gazetteer.GazetteerOperations
import api.catalogue.periods.PeriodsOperations
import api.kernel.operation.{Catalogue, Command, Operation}
import operations.registry.{Handlers, OperationReference, Tool}

import sttp.shared.Identity
import sttp.tapir.server.ServerEndpoint
import sttp.tapir.server.netty.sync.NettySyncServerOptions

import java.time.Clock

import scala.caps.SharedCapability

final class CatalogueComposition(
    val agents: AgentsComposition,
    private val clock: Clock,
    val attestations: AttestationService,
    val eventJobs: EventJobs^,
    val eventLinks: EventLinkService,
    val events: EventService,
    val eventsLimits: EventsControllers.Limits,
    val findingChecks: FindingCheckService,
    val findingPlacements: FindingPlacements,
    val gazetteer: GazetteerService,
    val gazetteerFiles: Gazetteer.Files^,
    val gazetteerLimits: GazetteerControllers.Limits,
    val gazetteerSettings: CatalogueJobs.Settings,
    val liveEvents: Option[Live[EventComponents]] = None,
    val mapTiles: Live[MapTileService],
    val periods: PeriodService,
    val periodsBounds: PeriodoDataset.Bounds,
    val periodsSources: PeriodsSources,
    val placeChecks: PlaceCheckService,
    val placeScope: PlaceScopeService,
    val places: PlaceService,
    val placesLimits: PlacesControllers.Limits,
    val siteTypes: Service
) extends SharedCapability:
  export agents.{
    admitted as _,
    endpoints as _,
    listing as _,
    options as _,
    references as _,
    requirements as _,
    served as _,
    servedWith as _,
    tools as _,
    *
  }
  private[server] def options: NettySyncServerOptions = agents.options
  private[server] def admitted[Op[_, _]](
      catalogue: Catalogue[Op],
      handlers: Handlers[Op]^
  )(using transport: StreamResponse.Transport): Vector[ServerEndpoint[Any, Identity]] =
    agents.admitted(catalogue, handlers)
  private[server] def servedWith(
      rest: Vector[ServerEndpoint[Any, Identity]],
      offered: Vector[Tool],
      pages: Vector[ServerEndpoint[Any, Identity]]
  ): Vector[ServerEndpoint[Any, Identity]] =
    agents.servedWith(rest = rest, offered = offered, pages = pages)
  private[server] def endpoints(using
      transport: StreamResponse.Transport = StreamResponse.Transport.unavailable
  ): Vector[ServerEndpoint[Any, Identity]] =
    agents.endpoints ++
      admitted[PeriodsOperations](PeriodsOperations, periodsHandlers) ++
      admitted[GazetteerOperations](GazetteerOperations, gazetteerHandlers)
  private[server] def tools: Vector[Tool] =
    agents.tools ++
      registry.tools[PeriodsOperations](PeriodsOperations, Tool.Rendering.of(PeriodsOperations)) ++
      registry.tools[GazetteerOperations](GazetteerOperations, Tool.Rendering.of(GazetteerOperations))
  private[server] def references: Vector[OperationReference] =
    agents.references ++ registry.references(PeriodsOperations) ++ registry.references(GazetteerOperations)
  lazy val listing: Command.Listing = Command.Listing(
    agents.listing.commands ++
      registry.commands[PeriodsOperations](PeriodsOperations) ++
      registry.commands[GazetteerOperations](GazetteerOperations)
  )
  lazy val requirements: Operation.Requirements = Operation.Requirements(
    agents.requirements.all ++ PeriodsOperations.requirements ++ GazetteerOperations.requirements
  )
  private[server] def served(using
      transport: StreamResponse.Transport = StreamResponse.Transport.unavailable
  ): Vector[ServerEndpoint[Any, Identity]] =
    servedWith(rest = endpoints, offered = tools, pages = Vector.empty)
  lazy val eventWrites: EventsControllers.Writes = EventsControllers.Writes(eventJobs, eventsRunner)
  lazy val eventsRunner: EventsJobRunner = new EventsJobRunner(jobs, eventJobs, answers)
  lazy val gazetteerControllers: GazetteerControllers =
    new GazetteerControllers(gazetteer, gazetteerFiles, jobs, runner, gazetteerLimits, registeredGazetteers)
  lazy val gazetteerHandlers: GazetteerHandlers =
    new GazetteerHandlers(gazetteerControllers, authorizer)
  lazy val periodsControllers: PeriodsControllers = PeriodsControllers(periods, periodsSources, periodsBounds)
  lazy val periodsHandlers: PeriodsHandlers = PeriodsHandlers(periodsControllers, authorizer)
  lazy val placesControllers: PlacesControllers = new PlacesControllers(places, placesLimits, refinement)
  lazy val refinement: RefineSites =
    new RefineSites(plugins, pluginGuard, pluginHttp, siteTypes, jobs, gazetteerSettings.batch)
  lazy val registeredGazetteers: RegisteredGazetteers =
    RegisteredGazetteers(plugins, pluginGuard, pluginHttp, gazetteer, gazetteerSettings.batch)
  lazy val runner: CatalogueJobs = new CatalogueJobs(
    jobs = jobs,
    gazetteer = gazetteer,
    files = gazetteerFiles,
    periods = periods,
    periodSources = periodsSources,
    bounds = periodsBounds,
    clock = clock,
    settings = gazetteerSettings,
    contributions = registeredGazetteers
  )
