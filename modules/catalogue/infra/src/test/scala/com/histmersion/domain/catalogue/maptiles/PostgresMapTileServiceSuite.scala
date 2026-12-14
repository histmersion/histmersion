package com.histmersion
package domain.catalogue.maptiles

import domain.catalogue.events.{Event, EventService, GeometryCodec, PostgresEventRepository}
import domain.catalogue.gazetteer.GazetteerService
import domain.catalogue.places.{PlaceService, PostgresPlaceRepository}
import domain.kernel.time.Year
import util.database.{Instance, TestDatabase}

import java.time.{Clock, Instant, ZoneOffset}

final class PostgresMapTileServiceSuite extends MapTileServiceContract:
  protected def withFixture[A](use: MapTileServiceContract.Fixture => A): A =
    TestDatabase.scratch("catalogue_maptiles") { conf =>
      TestDatabase.opened(conf, Instance.Holder("maptiles-service-suite")) { database =>
        val _ = database.migrate().fold(p => fail(p.toString), identity)
        val settings = MapTileServiceContract.settings
        val repository = PostgresEventRepository(
          Vector.empty,
          EventService.Tolerance.Km(150.0),
          EventService.Tolerance.Years(100L),
          EventService.Limit(100),
          EventService.Tolerance.Km(300.0),
          EventService.Tolerance.Years(100L)
        )
        val events = EventService(
          database.transactor,
          repository,
          Event.Query.SourceFilter.none,
          Vector.empty,
          GeometryCodec(),
          Clock.fixed(Instant.parse("2026-12-12T00:00:00Z"), ZoneOffset.UTC)
        )
        use(
          MapTileServiceContract.Fixture(
            MapTileService(
              database.transactor,
              TileRepo(repository, Event.Query.SourceFilter.none, None),
              MvtWriter(),
              MapTileServiceContract.live(settings)
            ),
            PlaceService(
              database.transactor,
              PostgresPlaceRepository(GazetteerService.ToleranceKm(10.0)),
              PlaceService.Site(Year(1500L))
            ),
            events,
            settings
          )
        )
      }
    }
