package com.histmersion
package domain.catalogue.maptiles

import domain.catalogue.events.{Event, EventService}
import domain.catalogue.places.{Place, PlaceService}
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.time.Year
import util.runtime.Live

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.util.concurrent.atomic.AtomicReference

import scala.caps.SharedCapability

abstract class MapTileServiceContract extends FunSuite, SharedCapability:
  import MapTileServiceContract.Fixture as TileFixture

  protected def withFixture[A](use: TileFixture => A): A
  private given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
  private given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
  private given Creator = Creator.Manual(Creator.Part.Known(Creator.Surface.Rest))

  private def world(layer: MapTileService.Layer = MapTileService.Layer.Sites): MapTileService.Query =
    MapTileService.Query(layer, TileCoord.Zoom(0), TileCoord.Column(0L), TileCoord.Row(0L))

  private def seed(f: TileFixture): Unit =
    Vector("Z", "a", "é", "𐐀").foreach { suffix =>
      val _ = f.places
        .add(
          Place.Add(
            Place.Id.lifted(s"tile_$suffix"),
            Place.Label.lifted(s"Place $suffix"),
            Place.Kind("site"),
            Place.Point(Place.Lat(40.0), Place.Lon(34.6)),
            Place.Source("manual"),
            Vector.empty,
            None,
            Some(Place.Period(start = Some(Year(-1600L)), end = Some(Year(-1200L))))
          )
        )
        .fold(p => fail(p.toString), identity)
    }
    val _ = f.places
      .add(
        Place.Add(
          Place.Id("tile_unknown"),
          Place.Label("No known date"),
          Place.Kind("site"),
          Place.Point(Place.Lat(40.0), Place.Lon(34.6)),
          Place.Source("manual"),
          Vector.empty,
          None,
          None
        )
      )
      .fold(p => fail(p.toString), identity)
    put(f, Event.Id("tile_battle"), Event.TimeSpan(notBefore = Some(Year(-1310L)), notAfter = Some(Year(-1290L))))
    put(f, Event.Id("tile_undated"), Event.TimeSpan())

  private def put(f: TileFixture, id: Event.Id, span: Event.TimeSpan): Unit =
    val _ = f.events
      .put(
        id,
        Event.Put(
          Event.Label("A battle"),
          Event.Kind("battle"),
          span,
          Event.Historicity.Attested,
          Some(Event.Geometry("""{"type":"Point","coordinates":[34.6,40.0]}""")),
          None,
          None,
          None,
          None,
          None,
          Vector.empty,
          Vector.empty,
          Vector.empty
        )
      )
      .fold(p => fail(p.toString), identity)

  private def answer(f: TileFixture, query: MapTileService.Query): MapTileService.Answer =
    f.tiles.tile(query).fold(p => fail(p.toString), identity)

  private def ids(answer: MapTileService.Answer): Vector[String] =
    DecodedTile.read(answer.bytes).points.map(_.properties("id"))

  test("sites use a total order across case, accents, punctuation and non-BMP ids"):
    withFixture { f =>
      seed(f)
      assertEquals(ids(answer(f, world())), Vector("tile_Z", "tile_a", "tile_é", "tile_𐐀"))
      assertEquals(answer(f, world()).status, MapTileService.Status.Ok)
    }

  test("dated and undated tiles omit labels that name nothing while retaining descriptive unnamed labels"):
    withFixture { f =>
      Vector("Untitled", "  uNnAmEd villa \t", "Unnamed", "Unnamed Gate of the Wall").zipWithIndex.foreach {
        (label, index) =>
          Vector(false, true).foreach { undated =>
            val _ = f.places
              .add(
                Place.Add(
                  Place.Id.lifted(s"tile_label_${index}_$undated"),
                  Place.Label.lifted(label),
                  Place.Kind("site"),
                  Place.Point(Place.Lat(40.0), Place.Lon(34.6)),
                  Place.Source("manual"),
                  Vector.empty,
                  None,
                  Option.unless(undated)(Place.Period(start = Some(Year(-1600L)), end = Some(Year(-1200L))))
                )
              )
              .fold(p => fail(p.toString), identity)
          }
      }
      assertEquals(ids(answer(f, world())), Vector("tile_label_3_false"))
      assertEquals(
        ids(answer(f, world().modify(_.undated).setTo(MapTileService.Undated.Include))),
        Vector("tile_label_3_false", "tile_label_3_true")
      )
      assertEquals(f.tiles.rebuild, Right(()))
      val rebuilt = world()
        .modify(_.undated)
        .setTo(MapTileService.Undated.Include)
        .modify(_.events.filter.from)
        .setTo(Some(Year(-1500L)))
      assertEquals(ids(answer(f, rebuilt)), Vector("tile_label_3_false", "tile_label_3_true"))
    }

  test("time and type filters select sites while unrelated layer filters leave their bytes and tag alone"):
    withFixture { f =>
      seed(f)
      val base = world()
      val outside =
        base.modify(_.events.filter.from).setTo(Some(Year(-1000L))).modify(_.events.filter.to).setTo(Some(Year(-900L)))
      assertEquals(answer(f, outside).bytes, Vector.empty)
      assertEquals(answer(f, base.modify(_.siteType).setTo(Some(TileFeatures.Text("settlement")))).bytes, Vector.empty)
      val unrelated = base
        .modify(_.events.kind)
        .setTo(Some(Event.Query.Kind("eruption")))
        .modify(_.provider)
        .setTo(Some(TileFeatures.Text("source")))
      assertEquals(answer(f, base).bytes, answer(f, unrelated).bytes)
      assertEquals(answer(f, base).etag, answer(f, unrelated).etag)
    }

  test("undated sites and events are requested explicitly, with dated evidence counted once"):
    withFixture { f =>
      seed(f)
      val sites = world().modify(_.undated).setTo(MapTileService.Undated.Include)
      assertEquals(ids(answer(f, sites)).toSet, Set("tile_Z", "tile_a", "tile_é", "tile_𐐀", "tile_unknown"))
      assertEquals(
        DecodedTile.read(answer(f, sites).bytes).points.find(_.properties("id") == "tile_unknown").get.properties("u"),
        "1"
      )
      val events = world(MapTileService.Layer.Events)
      assertEquals(ids(answer(f, events)), Vector("tile_battle"))
      assertEquals(
        ids(answer(f, events.modify(_.undated).setTo(MapTileService.Undated.Include))),
        Vector("tile_battle", "tile_undated")
      )
      assertEquals(answer(f, events.modify(_.events.text).setTo(Some(Event.Query.Text("missing")))).bytes, Vector.empty)
      assertEquals(
        answer(f, events.modify(_.events.kind).setTo(Some(Event.Query.Kind("eruption")))).bytes,
        Vector.empty
      )
    }

  test("request-version tags differ for identical content, and conditionals accept weak tags and lists"):
    withFixture { f =>
      seed(f)
      val base = world()
      val original = answer(f, base)
      val narrowed = answer(
        f,
        base.modify(_.events.filter.from).setTo(Some(Year(-1500L))).modify(_.events.filter.to).setTo(Some(Year(-1300L)))
      )
      assertEquals(original.bytes, narrowed.bytes)
      assertNotEquals(original.etag, narrowed.etag)
      val raw = MapTileService.Etag.rawOf(original.etag)
      Vector(raw, s"W/$raw", s"\"other\", W/$raw", "*").foreach { header =>
        val held = answer(f, base.modify(_.ifNoneMatch).setTo(Some(MapTileService.Etag.lifted(header))))
        assertEquals(held.status, MapTileService.Status.NotModified)
        assertEquals(held.bytes, Vector.empty)
      }
    }

  test("a committed catalogue write invalidates the kept tile; a refused write changes nothing"):
    withFixture { f =>
      seed(f)
      val before = answer(f, world(MapTileService.Layer.Events))
      put(f, Event.Id("tile_second"), Event.TimeSpan(notBefore = Some(Year(-1300L)), notAfter = Some(Year(-1300L))))
      val after = answer(f, world(MapTileService.Layer.Events))
      assertNotEquals(before.etag, after.etag)
      assertNotEquals(before.bytes, after.bytes)
      assert(f.events.delete(Event.Id("tile_missing")).isLeft)
      assertEquals(answer(f, world(MapTileService.Layer.Events)).etag, after.etag)
    }

  test("changing event evidence refreshes an undated site's selection across time windows"):
    withFixture { f =>
      seed(f)
      val query = world()
      val before = answer(f, query)
      assert(!ids(before).contains("tile_unknown"))
      val id = Event.Id("tile_evidence")
      val request = Event.Put(
        label = Event.Label("Evidence for the undated site"),
        kind = Event.Kind("battle"),
        timeSpan = Event.TimeSpan(notBefore = Some(Year(-1310L)), notAfter = Some(Year(-1290L))),
        historicity = Event.Historicity.Attested,
        geometry = None,
        placeId = Some(Place.Id("tile_unknown")),
        parentId = None,
        description = None,
        citekey = None,
        scale = None,
        datings = Vector.empty,
        edges = Vector.empty,
        participants = Vector.empty
      )
      val _ = f.events.put(id, request).fold(p => fail(p.toString), identity)
      val after = answer(f, query)
      assertNotEquals(before.etag, after.etag)
      assert(ids(after).contains("tile_unknown"))
      val later = query.modify(_.events.filter.from).setTo(Some(Year(1L)))
      assert(!ids(answer(f, later)).contains("tile_unknown"))
      val moved =
        request.modify(_.timeSpan).setTo(Event.TimeSpan(notBefore = Some(Year(10L)), notAfter = Some(Year(20L))))
      val _ = f.events.put(id, moved).fold(p => fail(p.toString), identity)
      assert(ids(answer(f, later)).contains("tile_unknown"))
      val _ = f.events.delete(id).fold(p => fail(p.toString), identity)
      assertEquals(answer(f, query).bytes, before.bytes)
    }

  test("crowded cells conserve counts, deepest zoom returns every item, rebuild preserves content and generations"):
    withFixture { f =>
      seed(f)
      val _ = f.settings.updateAndGet(_.modify(_.grid.points).setTo(TileGrid.MaxPoints(1)))
      val query = world().modify(_.undated).setTo(MapTileService.Undated.Include)
      val grouped = answer(f, query)
      val cells = DecodedTile.read(grouped.bytes).points
      assertEquals(cells.size, 1)
      assertEquals(cells.head.properties("n"), "5")
      assertEquals(cells.head.properties("u"), "1")
      assertEquals(f.tiles.rebuild, Right(()))
      val _ = f.settings.updateAndGet(_.modify(_.cacheBytes).setTo(MapTileService.CacheBytes(0L)))
      val _ = answer(f, query.modify(_.events.filter.from).setTo(Some(Year(-1500L))))
      assertEquals(answer(f, query).bytes, grouped.bytes)
      assertEquals(answer(f, query).etag, grouped.etag)
      val deep = query
        .modify(_.zoom)
        .setTo(TileCoord.Zoom(11))
        .modify(_.column)
        .setTo(TileCoord.Column(1220L))
        .modify(_.row)
        .setTo(TileCoord.Row(775L))
      assertEquals(ids(answer(f, deep)).size, 5)
    }

  test("coordinates outside the grid are refused, including with a conditional tag"):
    withFixture { f =>
      val invalid =
        world().modify(_.column).setTo(TileCoord.Column(1L)).modify(_.ifNoneMatch).setTo(Some(MapTileService.Etag("*")))
      assert(f.tiles.tile(invalid).isLeft)
      assert(f.tiles.tile(world().modify(_.zoom).setTo(TileCoord.Zoom(12))).isLeft)
    }

  test("an empty site type selects all sites even before the default request fills the cache"):
    withFixture { f =>
      seed(f)
      val empty = answer(f, world().modify(_.siteType).setTo(Some(TileFeatures.Text(""))))
      assertEquals(ids(empty), Vector("tile_Z", "tile_a", "tile_é", "tile_𐐀"))
      val default = answer(f, world())
      assertEquals(default.bytes, empty.bytes)
      assertEquals(default.etag, empty.etag)
      val blank = answer(f, world().modify(_.siteType).setTo(Some(TileFeatures.Text("  "))))
      assertEquals(blank.bytes, default.bytes)
    }

  test("a repeated event write advances its tag even when the tile bytes stay the same"):
    withFixture { f =>
      seed(f)
      val span = Event.TimeSpan(notBefore = Some(Year(-1310L)), notAfter = Some(Year(-1290L)))
      Vector("one", "two", "three", "four", "repeat").foreach { suffix =>
        put(f, Event.Id.lifted(s"tile_$suffix"), span)
      }
      val query = world(MapTileService.Layer.Events)
      val before = answer(f, query)
      put(f, Event.Id("tile_repeat"), span)
      val after = answer(f, query)
      assertEquals(after.bytes, before.bytes)
      assertNotEquals(after.etag, before.etag)
    }

  test("an explicit false context retains its request tag while selecting the same events"):
    withFixture { f =>
      seed(f)
      val query = world(MapTileService.Layer.Events)
      val omitted = answer(f, query)
      val explicit = answer(
        f,
        query
          .modify(_.requested)
          .setTo(
            Some(
              MapTileService.Requested(query.events, Some(Event.Query.Context.Off))
            )
          )
      )
      assertEquals(explicit.bytes, omitted.bytes)
      assertNotEquals(explicit.etag, omitted.etag)
    }

  test("an unavailable media layer remains missing with a wildcard conditional"):
    withFixture { f =>
      val query = world(MapTileService.Layer.Media).modify(_.ifNoneMatch).setTo(Some(MapTileService.Etag("*")))
      val answer = f.tiles.tile(query)
      assertEquals(
        answer.left.toOption.map(_.head),
        Some(MapTileService.Problem.LayerUnavailable(MapTileService.Layer.Media))
      )
    }

  test("a new site and a point override invalidate the cached sites tile"):
    withFixture { f =>
      seed(f)
      val before = answer(f, world())
      val _ = f.places
        .add(
          Place.Add(
            Place.Id("tile_added"),
            Place.Label("Added after caching"),
            Place.Kind("site"),
            Place.Point(Place.Lat(40.0), Place.Lon(34.6)),
            Place.Source("manual"),
            Vector.empty,
            None,
            Some(Place.Period(start = Some(Year(-1600L)), end = Some(Year(-1200L))))
          )
        )
        .fold(p => fail(p.toString), identity)
      assertEquals(f.tiles.rebuild, Right(()))
      val after = answer(f, world())
      assertNotEquals(before.etag, after.etag)
      assert(ids(after).contains("tile_added"))
      val _ = f.places
        .setOverrideStored(
          Place.Id("tile_added"),
          Place.OverrideEdit.Put(
            kind = None,
            period = None,
            reason = Some(Place.Override.Reason("move the marker")),
            point = Some(Place.Point(Place.Lat(0.0), Place.Lon(34.6)))
          )
        )
        .fold(p => fail(p.toString), identity)
      assertEquals(f.tiles.rebuild, Right(()))
      val moved = answer(f, world())
      assertNotEquals(after.etag, moved.etag)
      assertEquals(DecodedTile.read(moved.bytes).points.find(_.properties("id") == "tile_added").get.y, 2048L)
    }

  test("an undated site shown by a dated event is counted once in a crowded cell"):
    withFixture { f =>
      seed(f)
      val _ = f.events
        .put(
          Event.Id("tile_evidence"),
          Event.Put(
            Event.Label("Evidence for the undated site"),
            Event.Kind("battle"),
            Event.TimeSpan(notBefore = Some(Year(-1310L)), notAfter = Some(Year(-1290L))),
            Event.Historicity.Attested,
            None,
            Some(Place.Id("tile_unknown")),
            None,
            None,
            None,
            None,
            Vector.empty,
            Vector.empty,
            Vector.empty
          )
        )
        .fold(p => fail(p.toString), identity)
      val item = DecodedTile.read(answer(f, world()).bytes).points.find(_.properties("id") == "tile_unknown").get
      assert(!item.properties.contains("u"))
      val _ = f.settings.updateAndGet(_.modify(_.grid.points).setTo(TileGrid.MaxPoints(1)))
      val query = world().modify(_.undated).setTo(MapTileService.Undated.Include)
      val cell = DecodedTile.read(answer(f, query).bytes).points.head
      assertEquals(cell.properties("n"), "5")
      assert(!cell.properties.contains("u"))
    }

object MapTileServiceContract:
  final case class Fixture(
      tiles: MapTileService,
      places: PlaceService,
      events: EventService,
      settings: AtomicReference[MapTileService.Settings]
  )

  def settings: AtomicReference[MapTileService.Settings] = AtomicReference(
    MapTileService.Settings(
      TileGrid(TileCoord.Zoom(11), TileGrid.MaxPoints(600), TileGrid.CellPixels(32), MvtWriter().extent),
      MapTileService.CacheBytes(1048576L),
      TileCoord.Zoom(6),
      Year(1500L)
    )
  )

  def live(settings: AtomicReference[MapTileService.Settings]): Live[MapTileService.Settings] =
    new Live[MapTileService.Settings]:
      def current: MapTileService.Settings = settings.get()
