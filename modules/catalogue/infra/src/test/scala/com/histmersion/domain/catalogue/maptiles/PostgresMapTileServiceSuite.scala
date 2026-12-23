package com.histmersion
package domain.catalogue.maptiles

import domain.catalogue.events.TileRead
import domain.catalogue.events.{Event, EventService, GeometryCodec, PostgresEventRepository}
import domain.catalogue.gazetteer.GazetteerService
import domain.catalogue.places.{Place, PlaceService, PostgresPlaceRepository}
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.time.Year
import util.database.{Instance, TestDatabase}

import hearth.kindlings.optics.syntax.*

import java.time.{Clock, Instant, ZoneOffset}

import scala.io.Source

final class PostgresMapTileServiceSuite extends MapTileServiceContract:
  test("preparation retains opaque legacy ranges for SQL aggregation without admitting calendar year zero"):
    withFixture { f =>
      val resource = Source.fromResource("maptiles/zero-period.sql")
      val fixture = try resource.mkString
      finally resource.close()
      TestDatabase.scripted(suite = "catalogue_maptiles", script = fixture)
      val _ = f.settings.updateAndGet(_.modify(_.grid.points).setTo(TileGrid.MaxPoints(1)))
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      assertEquals(f.tiles.rebuild, Right(()))
      val query =
        MapTileService.Query(MapTileService.Layer.Sites, TileCoord.Zoom(0), TileCoord.Column(0L), TileCoord.Row(0L))
      val answer = f.tiles.tile(query).fold(p => fail(p.toString), identity)
      val cells = DecodedTile.read(answer.bytes).points
      assertEquals(cells.size, 1)
      assertEquals(cells.head.properties("n"), "2")
      assert(Year.fromLong(0L).isLeft)
    }

  test("a place write reaches the sites layer at the next rebuild, the earlier snapshot answering until then"):
    withFixture { f =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Creator = Creator.Manual(Creator.Part.Known(Creator.Surface.Rest))
      val query =
        MapTileService.Query(MapTileService.Layer.Sites, TileCoord.Zoom(0), TileCoord.Column(0L), TileCoord.Row(0L))
      def shown(): (Vector[String], MapTileService.Etag) =
        val answer = f.tiles.tile(query).fold(p => fail(p.toString), identity)
        (DecodedTile.read(answer.bytes).points.map(_.properties("id")), answer.etag)
      val (before, tag) = shown()
      assertEquals(before, Vector.empty)
      val _ = f.places
        .add(
          Place.Add(
            Place.Id("tile_late"),
            Place.Label("Added after the snapshot"),
            Place.Kind("site"),
            Place.Point(Place.Lat(40.0), Place.Lon(34.6)),
            Place.Source("manual"),
            Vector.empty,
            None,
            Some(Place.Period(start = Some(Year(-1600L)), end = Some(Year(-1200L))))
          )
        )
        .fold(p => fail(p.toString), identity)
      assertEquals(shown(), (Vector.empty, tag))
      assertEquals(f.tiles.rebuild, Right(()))
      val (after, renewed) = shown()
      assertEquals(after, Vector("tile_late"))
      assertNotEquals(renewed, tag)
    }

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
              TileRepo(TileRead(repository), Event.Query.SourceFilter.none, None),
              MvtWriter(),
              MapTileServiceContract.live(settings)
            ),
            PlaceService(
              database.transactor,
              PostgresPlaceRepository(GazetteerService.ToleranceKm(10.0)),
              PlaceService.Site(Year(1500L), Place.Search.Candidates(200))
            ),
            events,
            settings
          )
        )
      }
    }
