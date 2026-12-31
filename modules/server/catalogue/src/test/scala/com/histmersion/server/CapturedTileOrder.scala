package com.histmersion
package server

import domain.catalogue.maptiles.{MapTileService, MvtWriter, TileCell, TileCoord, TileFeatures, TileGrid}
import domain.catalogue.places.Place
import kernel.boundary.text.Show.shown

import hearth.kindlings.optics.syntax.*
import munit.Assertions.*

import java.nio.charset.StandardCharsets.UTF_8
import java.security.MessageDigest
import java.util.HexFormat

object CapturedTileOrder:
  final case class Field(number: Int, wire: Int, bytes: Vector[Byte]) derives CanEqual
  final case class Feature(fields: Vector[Field], properties: Vector[(Vector[Byte], Vector[Field])]) derives CanEqual:
    def itemKey: Option[String] =
      def text(name: String): Option[String] =
        properties.collectFirst {
          case (key, Vector(Field(1, 2, value))) if String(key.toArray, UTF_8) == name =>
            String(value.toArray, UTF_8)
        }
      text("k").filter(key => text("id").contains(key) || text("uid").contains(key))

  final case class Layer(
      metadata: Vector[Field],
      features: Vector[Feature],
      keys: Map[Vector[Byte], Int],
      values: Map[Vector[Field], Int]
  )
  final case class Tile(metadata: Vector[Field], layers: Vector[Layer])

  def sha(bytes: Vector[Byte]): String =
    HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes.toArray))

  private def integer(bytes: Vector[Byte], start: Int): (Long, Int) =
    var position = start
    var shift = 0
    var value = 0L
    var ended = false
    while position < bytes.size && shift < 70 && !ended do
      val byte = bytes(position) & 255
      assert(shift < 63 || byte <= 1, "overflowing protobuf varint")
      value |= (byte & 127).toLong << shift
      ended = byte < 128
      position += 1
      shift += 7
    assert(ended, "truncated protobuf varint")
    (value, position)

  def integers(bytes: Vector[Byte]): Vector[Long] =
    val result = Vector.newBuilder[Long]
    var position = 0
    while position < bytes.size do
      val (value, end) = integer(bytes, position)
      result += value
      position = end
    result.result()

  def fields(bytes: Vector[Byte]): Vector[Field] =
    val result = Vector.newBuilder[Field]
    var position = 0
    while position < bytes.size do
      val (tag, start) = integer(bytes, position)
      val number = (tag >>> 3).toInt
      val wire = (tag & 7).toInt
      assert(number > 0, "zero protobuf field")
      val (payload, end) = wire match
        case 0 =>
          val (_, end) = integer(bytes, start)
          (start, end)
        case 1 => (start, start + 8)
        case 2 =>
          val (size, payload) = integer(bytes, start)
          assert(size >= 0 && size <= bytes.size - payload, "truncated protobuf message")
          (payload, payload + size.toInt)
        case 5 => (start, start + 4)
        case _ => fail("unsupported protobuf wire type")
      assert(end <= bytes.size, "truncated protobuf field")
      result += Field(number = number, wire = wire, bytes = bytes.slice(payload, end))
      position = end
    result.result()

  def varint(value: Long): Vector[Byte] =
    val result = Vector.newBuilder[Byte]
    var remaining = value
    while (remaining & ~127L) != 0 do
      result += ((remaining & 127) | 128).toByte
      remaining >>>= 7
    result += remaining.toByte
    result.result()

  def encode(fields: Vector[Field]): Vector[Byte] = fields.flatMap { field =>
    varint((field.number.toLong << 3) | field.wire) ++
      (if field.wire == 2 then varint(field.bytes.size.toLong) else Vector.empty) ++ field.bytes
  }

  def decoded(bytes: Vector[Byte]): Tile =
    val tile = fields(bytes)
    val layers = tile.filter(f => f.number == 3 && f.wire == 2).map { f =>
      val layer = fields(f.bytes)
      val keys = layer.filter(f => f.number == 3 && f.wire == 2).map(_.bytes)
      val values = layer.filter(f => f.number == 4 && f.wire == 2).map(f => fields(f.bytes))
      val features = layer.filter(f => f.number == 2 && f.wire == 2).map { f =>
        val feature = fields(f.bytes)
        val properties = feature.filter(f => f.number == 2 && f.wire == 2).flatMap { tags =>
          val indices = integers(tags.bytes)
          assert(indices.size % 2 == 0, "odd MVT property indices")
          indices.grouped(2).map { pair =>
            assert(
              pair(0) >= 0 && pair(0) < keys.size && pair(1) >= 0 && pair(1) < values.size,
              "MVT property index outside dictionary"
            )
            keys(pair(0).toInt) -> values(pair(1).toInt)
          }
        }
        Feature(feature.filterNot(f => f.number == 2 && f.wire == 2), properties)
      }
      Layer(
        layer.filterNot(f => f.wire == 2 && Set(2, 3, 4)(f.number)),
        features,
        keys.groupMapReduce(identity)(_ => 1)(_ + _),
        values.groupMapReduce(identity)(_ => 1)(_ + _)
      )
    }
    Tile(tile.filterNot(f => f.number == 3 && f.wire == 2), layers)

  def reordered(bytes: Vector[Byte], order: Vector[Int]): Vector[Byte] =
    val tile = fields(bytes)
    val layers = tile.filter(f => f.number == 3 && f.wire == 2)
    assertEquals(layers.size, 1, "captured ordering proofs have one layer")
    val layer = fields(layers.head.bytes)
    val keys = layer.filter(f => f.number == 3 && f.wire == 2).map(_.bytes)
    val values = layer.filter(f => f.number == 4 && f.wire == 2).map(_.bytes)
    val features = layer.filter(f => f.number == 2 && f.wire == 2)
    assertEquals(order.sorted, features.indices.toVector)
    var nextKeys = Vector.empty[Vector[Byte]]
    var nextValues = Vector.empty[Vector[Byte]]
    val changed = order.map { index =>
      val feature = fields(features(index).bytes).map { f =>
        if f.number == 2 && f.wire == 2 then
          val tags = integers(f.bytes)
          assert(tags.size % 2 == 0, "odd MVT property indices")
          val rewritten = tags
            .grouped(2)
            .flatMap { pair =>
              val key = keys(pair(0).toInt)
              val value = values(pair(1).toInt)
              if !nextKeys.contains(key) then nextKeys :+= key
              if !nextValues.contains(value) then nextValues :+= value
              varint(nextKeys.indexOf(key).toLong) ++ varint(nextValues.indexOf(value).toLong)
            }
            .toVector
          f.modify(_.bytes).setTo(rewritten)
        else f
      }
      Field(number = 2, wire = 2, bytes = encode(feature))
    }
    val groups = Map(
      2 -> changed,
      3 -> nextKeys.map(bytes => Field(number = 3, wire = 2, bytes = bytes)),
      4 -> nextValues.map(bytes => Field(number = 4, wire = 2, bytes = bytes))
    )
    var emitted = Set.empty[Int]
    val rewritten = layer.flatMap { f =>
      if f.wire == 2 && groups.contains(f.number) then
        if emitted(f.number) then Vector.empty
        else
          emitted += f.number
          groups(f.number)
      else Vector(f)
    }
    encode(tile.map(f => if f.number == 3 && f.wire == 2 then f.modify(_.bytes).setTo(encode(rewritten)) else f))

  def captured(next: Vector[Byte], length: Int, hash: String): Option[Vector[Byte]] =
    val tile = decoded(next)
    tile.layers match
      case Vector(layer) if layer.features.size <= 8 =>
        val indices = layer.features.indices.toVector
        if reordered(next, indices) != next then None
        else indices.permutations.map(reordered(next, _)).find(bytes => bytes.size == length && sha(bytes) == hash)
      case _ => None

  def verdict(next: Vector[Byte], master: Vector[Byte]): Option[CatalogueOracle.Verdict] =
    if next == master then Some(CatalogueOracle.Verdict.Same)
    else
      val actual = decoded(next)
      val expected = decoded(master)
      val equivalent = sameFields(actual = actual, expected = expected)
      val ordered = actual.layers.forall { layer =>
        val keys = layer.features.flatMap(_.itemKey)
        keys.size == layer.features.size && keys == itemOrder(keys)
      }
      val changedOrder = actual.layers.zip(expected.layers).exists((a, b) => a.features != b.features)
      Option.when(equivalent && ordered && changedOrder)(
        CatalogueOracle.Verdict.Intended(
          "owner-approved 2026-12-12: identical decoded MVT layers, metadata and feature multisets; item order equals InMemory's TileCell key order"
        )
      )

  def sameFields(actual: Tile, expected: Tile): Boolean =
    actual.metadata == expected.metadata && actual.layers.size == expected.layers.size &&
      actual.layers.zip(expected.layers).forall { (a, b) =>
        a.metadata == b.metadata && a.keys == b.keys && a.values == b.values &&
        a.features.groupMapReduce(identity)(_ => 1)(_ + _) == b.features.groupMapReduce(identity)(_ => 1)(_ + _)
      }

  def itemOrder(keys: Vector[String]): Vector[String] =
    val candidates = keys.map(key =>
      TileCell.Candidate(
        TileCell.Key.lift.carried(ServerText.lifted(key)),
        Place.Lat(0.0),
        Place.Lon(0.0),
        None,
        MapTileService.Undated.Exclude,
        Vector.empty
      )
    )
    val coordinate = TileCoord
      .of(z = TileCoord.Zoom(0), x = TileCoord.Column(0L), y = TileCoord.Row(0L), maximum = TileCoord.Zoom(0))
      .toOption
      .get
    val grid = TileGrid(TileCoord.Zoom(0), TileGrid.MaxPoints(1), TileGrid.CellPixels(64), MvtWriter().extent)
    TileCell
      .cells(coordinate, grid, candidates)
      .points
      .flatMap(_.properties.collectFirst { case (TileFeatures.Key.Key, TileFeatures.Value.Text(key)) =>
        key.shown
      })
