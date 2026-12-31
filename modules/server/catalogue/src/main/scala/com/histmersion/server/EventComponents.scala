package com.histmersion
package server

import config.catalogue.EventsConfig
import config.settings.{Layers, Ui}
import domain.catalogue.events.{
  CatalogueStanding,
  Event,
  EventJobs,
  EventMerge,
  EventsControllers,
  EventService,
  GeometryCodec,
  PostgresEventRepository
}
import domain.catalogue.places.PlaceScopeService
import domain.kernel.database.Transactor
import domain.kernel.problem.Problems
import domain.kernel.time.Year
import util.http.Http
import util.nonempty.NonEmptyVector
import util.runtime.{Graph, Hot, Live, Plan}
import util.settings.Setting

import hearth.kindlings.sconfigderivation.ConfigReader

import java.time.Clock

final case class EventComponents(
    service: EventService,
    settings: EventsConfig,
    map: Ui.Events,
    paging: EventComponents.Paging,
    jobs: EventJobs.Settings
):
  def controllers(
      scope: PlaceScopeService,
      standing: CatalogueStanding,
      citing: Event.ArticleRef.Citing
  ): EventsControllers =
    EventsControllers(service, scope, limits, GeometryCodec(), standing, citing)

  def limits: EventsControllers.Limits =
    EventsControllers.Limits(
      pageSize = paging.pageSize,
      correctionsPageSize = EventsControllers.Limits.PageSize.lift.carried(settings.correctionsLimit),
      maxPage = paging.maxPage,
      fullSetMax = EventsControllers.Limits.FullSetMax.lift.carried(settings.fullSetMax),
      citingArticles = EventsControllers.Limits.CitingArticles.lift.carried(settings.citingArticles),
      mapLimit = EventsControllers.Limits.MapLimit.lift.carried(map.mapLimit),
      outlineTolerance = EventsControllers.Limits.OutlineTolerance.lift.carried(map.outlineToleranceDeg),
      leadsKm = EventsControllers.Limits.LeadsKm.lift.carried(settings.leads.km),
      leadsYears = EventsControllers.Limits.LeadsYears.lift.carried(settings.leads.years),
      nearby = EventComponents.nearby(settings)
    )

object EventComponents:
  final case class Paging(pageSize: EventsControllers.Limits.PageSize, maxPage: EventsControllers.Limits.MaxPage)

  def catalogueInfos(conf: EventsConfig): Vector[Event.CatalogueInfo] =
    conf.catalogues.map(c =>
      Event.CatalogueInfo(
        id = Event.CatalogueInfo.Id.lift.carried(c.id),
        title = Event.CatalogueInfo.Title.lift.carried(c.title),
        licence = Event.CatalogueInfo.Licence.lift.carried(c.licence),
        citation = Event.CatalogueInfo.Citation.lift.carried(c.citation),
        home = Event.CatalogueInfo.Home.lift.carried(c.home)
      )
    )

  def nearby(settings: EventsConfig): Event.Lead.Nearby.Settings =
    Event.Lead.Nearby.Settings(
      km = EventService.Tolerance.Km.lift.carried(settings.leads.articleKm),
      largeVei = Event.CatalogueRef.Vei.lift.carried(settings.leads.largeVei),
      largeMagnitude = Event.CatalogueRef.Magnitude.lift.carried(settings.leads.largeMagnitude),
      limit = EventService.Limit.lift.carried(settings.leads.articleLimit)
    )

  def live(
      graph: Graph[Layers, Http^{}],
      readPaging: Layers -> Either[Problems, Paging]
  )(service: EventsConfig -> EventService)(using outbound: Http^): Either[Problems, Live[EventComponents]] =
    graph
      .node[EventComponents](
        Plan.Name("catalogue.events"),
        Vector.empty,
        Vector(Plan.Key("histmersion.events"), Plan.Key("histmersion.ui.events"), Plan.Key("histmersion.limits"))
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
          paging <- readPaging(building.config)
          jobs <- jobSettings(events)
        yield EventComponents(service(events), events, map, paging, jobs)
      }(using Hot.Release.nothing, outbound)
      .map(hot => Live.of(graph, hot))

  def jobSettings(conf: EventsConfig): Either[Problems, EventJobs.Settings] =
    for
      maxYear <- Year.lift
        .parsed(conf.maxYear)
        .left
        .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.events.max-year"))))
      region <- Event.Query.Area
        .parse(Event.Query.Area.Raw.lift.carried(conf.region))
        .toRight(NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.events.region"))))
    yield EventJobs.Settings(
      catalogues = catalogueInfos(conf),
      maxYear = maxYear,
      defaultLimit = EventJobs.Limit.lift.carried(conf.defaultLimit),
      tolerance = EventMerge.Tolerance(
        km = EventService.Tolerance.Km.lift.carried(conf.mergeKm),
        years = EventService.Tolerance.Years.lift.carried(conf.mergeYears)
      ),
      region = Some(region),
      regionVei = EventJobs.Vei.lift.carried(conf.gvp.regionMinVei),
      outsideVei = EventJobs.Vei.lift.carried(conf.gvp.outsideMinVei),
      regionMagnitude = EventJobs.Magnitude.lift.carried(conf.noaa.regionMinMagnitude),
      outsideMagnitude = EventJobs.Magnitude.lift.carried(conf.noaa.outsideMinMagnitude),
      rederiveBatch = EventJobs.Batch.lift.carried(conf.rederiveBatch),
      linksBatch = EventJobs.Batch.lift.carried(conf.links.batch),
      kindOrder = EventJobs.kindOrder(EventJobs.Classes.lift.carried(conf.wikidata.classes))
    )

  def postgres(transactor: Transactor, clock: Clock, sources: Event.Query.SourceFilter)(
      settings: EventsConfig
  ): EventService =
    EventService(transactor, repository(settings), sources, catalogueInfos(settings), GeometryCodec(), clock)

  def repository(settings: EventsConfig): PostgresEventRepository =
    PostgresEventRepository(
      catalogues = catalogueInfos(settings),
      linksKm = EventService.Tolerance.Km.lift.carried(settings.links.km),
      linksYears = EventService.Tolerance.Years.lift.carried(settings.links.years),
      nearFindingsLimit = EventService.Limit.lift.carried(settings.links.nearFindings),
      leadsKm = EventService.Tolerance.Km.lift.carried(settings.leads.km),
      leadsYears = EventService.Tolerance.Years.lift.carried(settings.leads.years)
    )
