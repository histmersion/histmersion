package com.histmersion
package server

import domain.catalogue.maptiles.{GridCell, TileCell, TileCoord, TileGrid}
import domain.catalogue.places.Place
import kernel.Newtype
import kernel.boundary.text.Show.shown

import io.github.iltotore.iron.constraint.any.Pure

import java.nio.charset.StandardCharsets.UTF_8

object GridTileOrder:
  private object Whole extends Newtype[Int, Pure]:
    def zoom(value: Int): TileCoord.Zoom = TileCoord.Zoom.lift.rewrapped(carry(value))
    def count(value: Int): TileCell.Count = TileCell.Count.lift.rewrapped(carry(value))

  private object Index extends Newtype[Long, Pure]:
    def column(value: Long): TileCoord.Column = TileCoord.Column.lift.rewrapped(carry(value))
    def row(value: Long): TileCoord.Row = TileCoord.Row.lift.rewrapped(carry(value))
    def grid(value: Long): GridCell.Index = GridCell.Index.lift.rewrapped(carry(value))

  private object Decimal extends Newtype[Double, Pure]:
    def sum(value: Double): GridCell.Sum = GridCell.Sum.lift.rewrapped(carry(value))

  def verdict(next: Vector[Byte], master: Vector[Byte], path: String, grid: TileGrid): Option[CatalogueOracle.Verdict] =
    val parts = path.split('/').map(_.toLong)
    require(parts.length == 3 && parts(0) >= 0 && parts(0) <= 22)
    val coordinate = TileCoord
      .of(z = Whole.zoom(parts(0).toInt), x = Index.column(parts(1)), y = Index.row(parts(2)), maximum = grid.maximum)
      .toOption
      .get
    val actual = CapturedTileOrder.decoded(next)
    val expected = CapturedTileOrder.decoded(master)
    val ordered = actual.layers.forall(layer => inOrder(layer, coordinate, grid))
    val changed = actual.layers.zip(expected.layers).exists((a, b) => a.features != b.features)
    Option.when(CapturedTileOrder.sameFields(actual = actual, expected = expected) && ordered && changed)(
      CatalogueOracle.Verdict.Intended(
        "identical decoded MVT metadata, dictionaries and feature multisets; each clustered cell's key and position agree with the requested grid and its order equals InMemory GridCell.merge"
      )
    )

  private def inOrder(layer: CapturedTileOrder.Layer, coordinate: TileCoord, grid: TileGrid): Boolean =
    val extent = grid.extent.shown.toInt
    val units = extent * grid.pixels.shown.toInt.max(1).min(512) / 512
    val perSide = (extent / units.max(1)).max(1)
    require(units > 0)
    require(
      layer.metadata.filter(_.number == 5).map(f => CapturedTileOrder.integers(f.bytes)) == Vector(
        Vector(extent.toLong)
      )
    )
    val rows = layer.features.map { feature =>
      def value(name: String): Vector[CapturedTileOrder.Field] =
        val found = feature.properties.filter((key, _) => String(key.toArray, UTF_8) == name)
        require(found.size <= 1)
        found.headOption.map(_._2).getOrElse(Vector.empty)
      def text(name: String): Option[String] = value(name) match
        case Vector(CapturedTileOrder.Field(1, 2, bytes)) => Some(String(bytes.toArray, UTF_8))
        case Vector()                                     => None
        case _                                            => throw IllegalArgumentException("non-text tile key")
      def whole(name: String): Option[Long] = value(name) match
        case Vector(CapturedTileOrder.Field(6, 0, bytes)) =>
          val encoded = CapturedTileOrder.integers(bytes).head
          Some((encoded >>> 1) ^ -(encoded & 1))
        case Vector() => None
        case _        => throw IllegalArgumentException("non-integral cell count")
      val key = text("k").get
      val n = whole("n").getOrElse(1L)
      require(n > 0 && n <= Int.MaxValue)
      require(whole("z").contains(coordinate.z.shown.toLong))
      val geometry = feature.fields.filter(f => f.number == 4 && f.wire == 2)
      require(feature.fields.filter(_.number == 3).map(f => CapturedTileOrder.integers(f.bytes)) == Vector(Vector(1L)))
      require(geometry.size == 1)
      val commands = CapturedTileOrder.integers(geometry.head.bytes)
      require(commands.size == 3 && commands.head == 9L)
      def signed(value: Long): Long = (value >>> 1) ^ -(value & 1)
      val x = signed(commands(1))
      val y = signed(commands(2))
      require(x >= 0 && y >= 0 && x < extent && y < extent)
      val gx = coordinate.x.shown.toLong * perSide + x / units
      val gy = coordinate.y.shown.toLong * perSide + y / units
      if n == 1 then require(feature.itemKey.contains(key))
      else require(feature.itemKey.isEmpty && key == s"c${coordinate.z.shown}/$gx/$gy")
      GridCell(
        column = Index.grid(gx),
        row = Index.grid(gy),
        count = Whole.count(n.toInt),
        duplicates = TileCell.Count(0),
        x = Decimal.sum(x.toDouble * n),
        y = Decimal.sum(y.toDouble * n),
        duplicateX = Decimal.sum(0.0),
        duplicateY = Decimal.sum(0.0),
        low = None,
        high = None,
        west = Place.Lon(0.0),
        south = Place.Lat(0.0),
        east = Place.Lon(0.0),
        north = Place.Lat(0.0),
        one = TileCell.Key.lift.carried(ServerText.lifted(key))
      )
    }
    val unique = rows.map(row => (row.column, row.row)).distinct.size == rows.size
    val total = rows.map(_.count.shown.toLong).sum
    val limit =
      if coordinate.z.shown.toInt >= grid.maximum.shown.toInt then Int.MaxValue else grid.points.shown.toInt.max(1)
    unique && total > limit && GridCell.merge(coordinate.z, dated = rows, undated = Vector.empty).map(_.key.shown) ==
      layer.features.map(
        _.properties
          .collectFirst {
            case (key, Vector(CapturedTileOrder.Field(1, 2, bytes))) if String(key.toArray, UTF_8) == "k" =>
              String(bytes.toArray, UTF_8)
          }
          .get
      )
