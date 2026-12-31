package com.histmersion
package server

import domain.catalogue.events.{EventService, GeometryCodec}
import domain.catalogue.maptiles.{MapTileService, MvtWriter, TileCoord, TileGrid}
import domain.catalogue.places.{CatalogueState, Place}
import domain.catalogue.places.stored.SiteTypeDecoder
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.time.Year
import util.database.SharedState
import util.identity.Ids
import util.runtime.Live

import munit.FunSuite

import java.nio.charset.StandardCharsets.UTF_8
import java.time.{Clock, Instant, ZoneOffset}
import java.util.Random

final class CapturedTileOrderSuite extends FunSuite:
  import CapturedTileOrder.*

  private def text(value: String): Vector[Byte] = value.getBytes(UTF_8).toVector
  private def scalar(number: Int, value: Long): Field = Field(number = number, wire = 0, bytes = varint(value))
  private def blob(number: Int, bytes: Vector[Byte]): Field = Field(number = number, wire = 2, bytes = bytes)
  private def message(number: Int, fields: Vector[Field]): Field = blob(number, encode(fields))
  private def feature(id: Long, tags: Vector[Long]): Field =
    message(
      2,
      Vector(scalar(1, id), blob(2, tags.flatMap(varint)), scalar(3, 1), blob(4, Vector(9L, 10L, 20L).flatMap(varint)))
    )

  private def tile(features: Vector[Field]): Vector[Byte] =
    encode(
      Vector(
        message(
          3,
          Vector(scalar(15, 2L), blob(1, text("sites"))) ++ features ++
            Vector("k", "id", "label").map(k => blob(3, text(k))) ++
            Vector("a", "b", "A").map(v => message(4, Vector(blob(1, text(v))))) ++
            Vector(scalar(5, 4096L))
        )
      )
    )

  private val a = feature(1, Vector(0L, 0L, 1L, 0L, 2L, 2L))
  private val b = feature(2, Vector(0L, 1L, 1L, 1L, 2L, 2L))
  private val next: Vector[Byte] = reordered(tile(Vector(a, b)), Vector(0, 1))
  private val master: Vector[Byte] = reordered(next, Vector(1, 0))

  test("only a feature permutation in deterministic next order is intended"):
    assertEquals(verdict(next = next, master = next), Some(CatalogueOracle.Verdict.Same))
    assert(verdict(next = next, master = master).exists {
      case CatalogueOracle.Verdict.Intended(_)                                                                   => true
      case CatalogueOracle.Verdict.Same | CatalogueOracle.Verdict.NotYet(_) | CatalogueOracle.Verdict.Written(_) =>
        false
    })
    assertEquals(verdict(next = master, master = next), None)
    assertEquals(captured(next, master.size, sha(master)), Some(master))
    assertEquals(captured(next, master.size + 1, sha(master)), None)
    assertEquals(captured(next, master.size, "0" * 64), None)
    assertEquals(reordered(next, Vector(0, 1)), next)

  test("media item identities obey the same exact-field and twin-order proof"):
    val layer = fields(fields(next).head.bytes)
    val media = encode(
      Vector(
        message(
          3,
          layer.map(field => if field.number == 3 && field.bytes == text("id") then blob(3, text("uid")) else field)
        )
      )
    )
    val shuffled = reordered(media, Vector(1, 0))
    assert(verdict(next = media, master = shuffled).nonEmpty)
    assertEquals(verdict(next = shuffled, master = media), None)

  test("geometry, protobuf id, every property, duplicate multiplicity and layer metadata remain exact"):
    val moved =
      message(2, fields(b.bytes).map(f => if f.number == 4 then blob(4, Vector(9L, 11L, 20L).flatMap(varint)) else f))
    val layer = fields(fields(next).head.bytes)
    val metadataChanges =
      Vector(scalar(5, 8192L), scalar(15, 1L), blob(1, text("events")), message(4, Vector(blob(1, text("changed")))))
        .map(changed => encode(Vector(message(3, layer.map(f => if f.number == changed.number then changed else f)))))
    val changed = metadataChanges ++ Vector(
      tile(Vector(a, moved)),
      tile(Vector(a, feature(3, Vector(0L, 1L, 1L, 1L, 2L, 2L)))),
      tile(Vector(a, b, b)),
      encode(fields(next) :+ scalar(8, 1L)),
      next ++ next
    )
    changed.foreach(bytes => assertEquals(verdict(next = bytes, master = master), None))
    val duplicates = tile(Vector(a, a, b))
    assert(verdict(next = duplicates, master = reordered(duplicates, Vector(2, 0, 1))).nonEmpty)
    assertEquals(verdict(next = duplicates, master = master), None)

  test("dictionary or property layout changes alone do not qualify as feature ordering"):
    assertEquals(captured(tile(Vector(a, b)), master.size, sha(master)), None)
    val layer = fields(fields(next).head.bytes)
    val padded = encode(Vector(message(3, layer :+ message(4, Vector(blob(1, text("unused")))))))
    assertEquals(verdict(next = padded, master = next), None)
    assertEquals(verdict(next = tile(Vector(a, feature(2, Vector(1L, 1L, 0L, 1L, 2L, 2L)))), master = next), None)

  test("malformed protobuf and property indices fail closed"):
    val _ = intercept[AssertionError](decoded(Vector(26.toByte, 10.toByte)))
    val _ = intercept[AssertionError](decoded(tile(Vector(feature(1, Vector(0L))))))
    val _ = intercept[AssertionError](decoded(tile(Vector(feature(1, Vector(99L, 0L))))))
    val _ = intercept[AssertionError](decoded(Vector(15.toByte)))

  test("the accepted item order agrees with the actual InMemory twin across Unicode keys"):
    val keys = Vector("𐐀", "é", "a", "Z")
    val places = keys.map { key =>
      val id = Place.Id.lift.carried(ServerText.lifted(key))
      id -> Place(
        id,
        Place.Label.lift.carried(ServerText.lifted(s"Place $key")),
        Place.Kind("site"),
        geometry = Some(Place.Geometry("""{"type":"Point","coordinates":[34.6,40.0]}""")),
        period = Place.Period(Some(Year(-1600L)), Some(Year(-1200L))),
        siteType = Some(Place.Entry.SiteType("settlement"))
      )
    }.toMap
    val state = SharedState(CatalogueState(places = places))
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
    val settings = MapTileService.Settings(
      TileGrid(TileCoord.Zoom(11), TileGrid.MaxPoints(1200), TileGrid.CellPixels(64), MvtWriter().extent),
      MapTileService.CacheBytes(0L),
      TileCoord.Zoom(7),
      Year(1500L)
    )
    val twin =
      MapTileService.InMemory(state, MvtWriter(), Live.fixed(settings), events, GeometryCodec(), SiteTypeDecoder())
    given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
    val answer = twin
      .tile(
        MapTileService.Query(MapTileService.Layer.Sites, TileCoord.Zoom(0), TileCoord.Column(0L), TileCoord.Row(0L))
      )
      .toOption
      .get
    assertEquals(decoded(answer.bytes).layers.head.features.flatMap(_.itemKey), Vector("Z", "a", "é", "𐐀"))
    assert(verdict(next = answer.bytes, master = reordered(answer.bytes, Vector(3, 2, 1, 0))).nonEmpty)
