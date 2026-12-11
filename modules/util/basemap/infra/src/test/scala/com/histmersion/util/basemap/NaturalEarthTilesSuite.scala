package com.histmersion
package util.basemap

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import munit.FunSuite

import java.util.HexFormat

final class NaturalEarthTilesSuite extends FunSuite:
  private def label(properties: String, geometry: String): Vector[NaturalEarth.Label] =
    NaturalEarth
      .parse(
        Basemap.Text("synthetic.geojson"),
        readFromString[Json](s"""{"features":[{"properties":$properties,"geometry":$geometry}]}"""),
        NaturalEarth.FeatureLimit(16)
      )
      .getOrElse(fail("fixture parse"))

  private def limits: NaturalEarthTiles.Limits =
    NaturalEarthTiles.Limits(NaturalEarthTiles.Limits.Tiles(16), NaturalEarthTiles.Limits.Bytes(1024L))

  private def point: String = """{"type":"Point","coordinates":[0,0]}"""

  test("a label at the world centre has the canonical MVT fields and stable property dictionaries"):
    val labels = label(properties = """{"featurecla":"mountain","name":"Synthetic","min_label":0}""", geometry = point)
    val generated: Vector[NaturalEarthTiles.Tile] = NaturalEarthTiles
      .generate(labels, PmTiles.Zoom(0), limits, Basemap.Cancellation.never)
      .getOrElse(fail("generation"))
    assertEquals(generated.size, 1)
    val tile = generated.headOption.getOrElse(fail("missing tile"))
    assertEquals(tile.id, PmTiles.tileId(PmTiles.Zoom(0), PmTiles.TileColumn(0L), PmTiles.TileRow(0L)))
    val expected = HexFormat
      .of()
      .parseHex(
        "1a5178020a08706879736963616c121112060000010102021801220509802080201a046b696e641a086d696e5f7a6f6f6d1a046e616d6522060a047065616b22023000220b0a0953796e746865746963288020"
      )
      .toVector
    assertEquals(PmTiles.gunzip(tile.bytes), Right(expected))

  test("the top stored zoom keeps late labels while a maximum label zoom still expires them"):
    val late = label(properties = """{"featurecla":"desert","name":"Late","min_label":8}""", geometry = point)
    val generated: Vector[NaturalEarthTiles.Tile] = NaturalEarthTiles
      .generate(late, PmTiles.Zoom(1), limits, Basemap.Cancellation.never)
      .getOrElse(fail("late labels"))
    assertEquals(
      generated.map(_.id),
      Vector(PmTiles.tileId(PmTiles.Zoom(1), PmTiles.TileColumn(1L), PmTiles.TileRow(1L)))
    )
    val short =
      label(properties = """{"featurecla":"desert","name":"Short","min_label":3,"max_label":3}""", geometry = point)
    val expired: Vector[NaturalEarthTiles.Tile] = NaturalEarthTiles
      .generate(short, PmTiles.Zoom(4), limits, Basemap.Cancellation.never)
      .getOrElse(fail("maximum zoom"))
    assertEquals(
      expired.map(_.id),
      Vector(PmTiles.tileId(PmTiles.Zoom(2), PmTiles.TileColumn(2L), PmTiles.TileRow(2L)))
    )

  test("rivers cross tile boundaries and remain separate from point labels"):
    val river = label(
      properties = """{"featurecla":"river","name":"Crossing","min_label":0}""",
      geometry = """{"type":"LineString","coordinates":[[-10,1],[0,1],[10,1]]}"""
    )
    val generated: Vector[NaturalEarthTiles.Tile] = NaturalEarthTiles
      .generate(river, PmTiles.Zoom(1), limits, Basemap.Cancellation.never)
      .getOrElse(fail("river tiles"))
    val expected = Vector(
      PmTiles.tileId(PmTiles.Zoom(0), PmTiles.TileColumn(0L), PmTiles.TileRow(0L)),
      PmTiles.tileId(PmTiles.Zoom(1), PmTiles.TileColumn(0L), PmTiles.TileRow(0L)),
      PmTiles.tileId(PmTiles.Zoom(1), PmTiles.TileColumn(1L), PmTiles.TileRow(0L))
    ).sorted
    assertEquals(generated.map(_.id), expected)
    generated.foreach { tile =>
      val kept = VectorTiles.subset(tile.bytes, Basemap.Tile.Layers("rivers"), None, PmTiles.Zoom(1))
      assert(kept.exists(_.nonEmpty))
      val removed = VectorTiles.subset(tile.bytes, Basemap.Tile.Layers("physical"), None, PmTiles.Zoom(1))
      assertEquals(removed, Right(Vector.empty))
    }

  test("date-line and polar points stay in the last column and first row"):
    val polar = label(
      properties = """{"featurecla":"cape","name":"Polar","min_label":0}""",
      geometry = """{"type":"Point","coordinates":[180,90]}"""
    )
    val generated: Vector[NaturalEarthTiles.Tile] = NaturalEarthTiles
      .generate(polar, PmTiles.Zoom(2), limits, Basemap.Cancellation.never)
      .getOrElse(fail("polar label"))
    assertEquals(
      generated.map(_.id),
      Vector(
        PmTiles.tileId(PmTiles.Zoom(0), PmTiles.TileColumn(0L), PmTiles.TileRow(0L)),
        PmTiles.tileId(PmTiles.Zoom(1), PmTiles.TileColumn(1L), PmTiles.TileRow(0L)),
        PmTiles.tileId(PmTiles.Zoom(2), PmTiles.TileColumn(3L), PmTiles.TileRow(0L))
      ).sorted
    )

  test("tile and encoded-byte budgets fail atomically without a partial result"):
    val labels = label(properties = """{"featurecla":"plateau","name":"Bounded","min_label":0}""", geometry = point)
    val tinyTiles = NaturalEarthTiles.Limits(NaturalEarthTiles.Limits.Tiles(1), limits.bytes)
    assert(NaturalEarthTiles.generate(labels, PmTiles.Zoom(1), tinyTiles, Basemap.Cancellation.never).isLeft)
    val tinyBytes = NaturalEarthTiles.Limits(limits.tiles, NaturalEarthTiles.Limits.Bytes(1L))
    assert(NaturalEarthTiles.generate(labels, PmTiles.Zoom(0), tinyBytes, Basemap.Cancellation.never).isLeft)
    assertEquals(
      NaturalEarthTiles.generate(Vector.empty, PmTiles.Zoom(0), tinyBytes, Basemap.Cancellation.never),
      Right(Vector.empty)
    )

  test("invalid zooms and cancelled generation return typed failures"):
    val cancelled = new Basemap.Cancellation:
      def state: Basemap.Cancellation.State = Basemap.Cancellation.State.Cancelled
    assertEquals(
      NaturalEarthTiles.generate(Vector.empty, PmTiles.Zoom(0), limits, cancelled),
      Left(Basemap.Problem.Cancelled(Basemap.Layer.Labels.wire))
    )
    assert(NaturalEarthTiles.generate(Vector.empty, PmTiles.Zoom(27), limits, Basemap.Cancellation.never).isLeft)
