package com.histmersion
package domain.catalogue.maptiles

import domain.catalogue.events.{EventService, GeometryCodec}
import domain.catalogue.gazetteer.GazetteerService
import domain.catalogue.places.{CatalogueState, Place, PlaceService}
import domain.catalogue.places.refinement.{Service, SiteType}
import domain.catalogue.places.stored.SiteTypeDecoder
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import util.database.SharedState
import util.identity.Ids

import java.time.{Clock, Instant, ZoneOffset}
import java.util.Random

final class InMemoryMapTileServiceSuite extends MapTileServiceContract:
  protected def withFixture[A](use: MapTileServiceContract.Fixture => A): A =
    withState(SharedState(CatalogueState.empty))(use)

  private def withState[A](state: SharedState[CatalogueState])(use: MapTileServiceContract.Fixture => A): A =
    val settings = MapTileServiceContract.settings
    val clock = Clock.fixed(Instant.parse("2026-12-12T00:00:00Z"), ZoneOffset.UTC)
    val events = EventService.InMemory(
      state,
      GeometryCodec(),
      EventService.Proximity(
        EventService.Tolerance.Km(150.0),
        EventService.Tolerance.Years(100L),
        EventService.Limit(100),
        EventService.Tolerance.Km(300.0),
        EventService.Tolerance.Years(100L)
      ),
      clock,
      Ids(clock, Random(11))
    )
    use(
      MapTileServiceContract.Fixture(
        MapTileService.InMemory(
          state,
          MvtWriter(),
          MapTileServiceContract.live(settings),
          events,
          GeometryCodec(),
          SiteTypeDecoder()
        ),
        PlaceService.InMemory(
          state,
          GeometryCodec(),
          GazetteerService.ToleranceKm(10.0),
          candidates = Place.Search.Candidates(200)
        ),
        events,
        settings
      )
    )

  test("refining a site type invalidates its cached tile after every write"):
    given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
    given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
    val id = Place.Id("wikidata_q1")
    val state = SharedState(
      CatalogueState(
        places = Map(
          id -> Place(
            id = id,
            label = Place.Label("Refined site"),
            kind = Place.Kind("site"),
            geometry = Some(Place.Geometry("""{"type":"Point","coordinates":[34.6,40.0]}""")),
            importSource = Some(Place.ImportSource("wikidata")),
            siteType = Some(Place.Entry.SiteType("palace"))
          )
        )
      )
    )
    withState(state) { fixture =>
      val query = MapTileService.Query(
        MapTileService.Layer.Sites,
        TileCoord.Zoom(0),
        TileCoord.Column(0L),
        TileCoord.Row(0L),
        undated = MapTileService.Undated.Include
      )
      def answer: MapTileService.Answer = fixture.tiles.tile(query).fold(p => fail(p.toString), identity)
      var previous = answer
      assertEquals(DecodedTile.read(previous.bytes).points.map(_.properties("siteType")), Vector("palace"))
      val refinement = Service.InMemory(state)
      Vector(SiteType.Kind.Sanctuary -> "sanctuary", SiteType.Kind.Bridge -> "bridge").foreach { (kind, wire) =>
        assertEquals(refinement.setTypes(Vector(SiteType.Result(id, Some(kind)))), Right(()))
        val updated = answer
        assertNotEquals(updated.etag, previous.etag)
        assertEquals(DecodedTile.read(updated.bytes).points.map(_.properties("siteType")), Vector(wire))
        previous = updated
      }
    }
