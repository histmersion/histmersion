package com.histmersion
package server

import config.catalogue.EventsConfig
import config.settings.{Layers, Ui}
import domain.catalogue.events.{EventsControllers, EventService, PostgresEventRepository}
import domain.catalogue.places.PlaceScopeService
import domain.kernel.database.Transactor
import domain.kernel.paging.Paging
import domain.kernel.problem.Problems
import domain.library.search.PostgresEventSourceFilter
import util.http.Http
import util.nonempty.NonEmptyVector
import util.runtime.{Graph, Hot, Live, Plan}
import util.settings.Setting

import hearth.kindlings.sconfigderivation.ConfigReader

final case class EventComponents(service: EventService, settings: EventsConfig, map: Ui.Events):
  def controllers(scope: PlaceScopeService, pageSize: Paging.Size): EventsControllers =
    EventsControllers(service, scope, limits(pageSize))

  def limits(pageSize: Paging.Size): EventsControllers.Limits =
    EventsControllers.Limits(
      pageSize = EventsControllers.Limits.PageSize.lift.carried(pageSize),
      mapLimit = EventsControllers.Limits.MapLimit.lift.carried(map.mapLimit),
      outlineTolerance = EventsControllers.Limits.OutlineTolerance.lift.carried(map.outlineToleranceDeg),
      leadsKm = EventsControllers.Limits.LeadsKm.lift.carried(settings.leads.km),
      leadsYears = EventsControllers.Limits.LeadsYears.lift.carried(settings.leads.years)
    )

object EventComponents:
  def live(
      graph: Graph[Layers, Http^{}]
  )(service: EventsConfig -> EventService)(using outbound: Http^): Either[Problems, Live[EventComponents]] =
    graph
      .node[EventComponents](
        Plan.Name("catalogue.events"),
        Vector.empty,
        Vector(Plan.Key("histmersion.events"), Plan.Key("histmersion.ui.events"))
      ) { building =>
        for
          events <- EventsConfig
            .settings(building.config.resolved)
            .left
            .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.events"))))
          map <- ConfigReader[Ui.Events]
            .from(building.config.resolved.getValue("histmersion.ui.events"))
            .left
            .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.ui.events"))))
        yield EventComponents(service(events), events, map)
      }(using Hot.Release.nothing, outbound)
      .map(hot => Live.of(graph, hot))

  def postgres(transactor: Transactor)(settings: EventsConfig): EventService =
    EventService(
      transactor,
      PostgresEventRepository(
        catalogues = Composition.catalogueInfos(settings),
        linksKm = EventService.Tolerance.Km.lift.carried(settings.links.km),
        linksYears = EventService.Tolerance.Years.lift.carried(settings.links.years),
        nearFindingsLimit = EventService.Limit.lift.carried(settings.links.nearFindings),
        leadsKm = EventService.Tolerance.Km.lift.carried(settings.leads.km),
        leadsYears = EventService.Tolerance.Years.lift.carried(settings.leads.years)
      ),
      PostgresEventSourceFilter(),
      Composition.catalogueInfos(settings)
    )
