package com.histmersion
package server

import config.catalogue.{EventsConfig, MapTilesConfig, PlacesConfig}
import config.settings.Layers
import domain.catalogue.events.TileRead
import domain.catalogue.maptiles.{MapTileService, MvtWriter, TileCoord, TileGrid, TileRepo}
import domain.kernel.database.Transactor
import domain.kernel.problem.Problems
import domain.kernel.time.Year
import domain.library.search.PostgresEventSourceFilter
import domain.media.assets.{MapRepo, MediaMapLayer, PictureMapProjection}
import kernel.Newtype
import kernel.boundary.text.Show.shown
import util.database.SharedTransactor
import util.http.Http
import util.nonempty.NonEmptyVector
import util.runtime.{Graph, Hot, Live, Plan}
import util.settings.Setting

import io.github.iltotore.iron.constraint.any.Pure

object MapTilesComponents:
  private[server] def repository(transactor: Transactor & SharedTransactor, events: EventsConfig): TileRepo =
    TileRepo(
      TileRead(EventComponents.repository(events)),
      PostgresEventSourceFilter(),
      Some(MediaMapLayer(transactor, MapRepo(), PictureMapProjection()))
    )

  private type Bytes = Bytes.T
  private object Bytes extends Newtype[Long, Pure]:
    def of(megabytes: MapTilesConfig.Megabytes): Bytes = carry(megabytes.shown.toLong.max(1) * 1024 * 1024)

  def settings(conf: MapTilesConfig, places: PlacesConfig): Either[Problems, MapTileService.Settings] =
    Year.lift
      .parsed(places.modernFrom)
      .left
      .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.places.modern-from"))))
      .map { modern =>
        MapTileService.Settings(
          grid = TileGrid(
            maximum = TileCoord.Zoom.lift.carried(conf.maxZoom),
            points = TileGrid.MaxPoints.lift.carried(conf.maxPoints),
            pixels = TileGrid.CellPixels.lift.carried(conf.cellPx),
            extent = MvtWriter().extent
          ),
          cacheBytes = MapTileService.CacheBytes.lift.carried(Bytes.of(conf.cacheMb)),
          keptZoom = TileCoord.Zoom.lift.carried(conf.undatedKeptZoom),
          modernFrom = modern
        )
      }

  def live(graph: Graph[Layers, Http^{}], transactor: Transactor & SharedTransactor)(using
      outbound: Http^
  ): Either[Problems, Live[MapTileService]] =
    graph
      .node[MapTileService](
        Plan.Name("catalogue.maptiles"),
        Vector.empty,
        Vector(Plan.Key("histmersion.ui.map-tiles"), Plan.Key("histmersion.places"), Plan.Key("histmersion.events"))
      ) { building =>
        for
          conf <- MapTilesConfig
            .settings(building.config.resolved)
            .left
            .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.ui.map-tiles"))))
          places <- PlacesConfig
            .settings(building.config.resolved)
            .left
            .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.places"))))
          events <- EventsConfig
            .settings(building.config.resolved)
            .left
            .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.events"))))
          limits <- settings(conf, places)
          stored = repository(transactor, events)
          _ <- transactor.write(stored.rebuild(limits))
        yield MapTileService(
          transactor,
          stored,
          MvtWriter(),
          Live.fixed(limits)
        )
      }(using Hot.Release.nothing, outbound)
      .map(hot => Live.of(graph, hot))
