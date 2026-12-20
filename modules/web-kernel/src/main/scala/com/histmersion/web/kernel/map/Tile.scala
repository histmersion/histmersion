package com.histmersion
package web.kernel.map

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import scala.math.{atan, cos, floor, log, max, min, sinh, tan, toDegrees, toRadians, Pi}

final case class Tile(level: Tile.Level, column: Tile.Column, row: Tile.Row) derives CanEqual:
  def bounds: Bounds =
    val across = Tile.across(level)
    Bounds(
      west = Tile.longitudeAt(column.index.toDouble / across),
      south = Tile.latitudeAt((row.index + 1).toDouble / across),
      east = Tile.longitudeAt((column.index + 1).toDouble / across),
      north = Tile.latitudeAt(row.index.toDouble / across)
    )

object Tile:
  type Level = Level.T
  object Level extends Newtype[Int, Pure]:
    val deepest: Level = Level(24)

    def at(value: Int): Level = carry(max(0, value))

    extension (level: Level)
      def depth: Int = unwrap(level)
      def within(deepest: Level): Level = carry(min(unwrap(level), unwrap(deepest)))
      def deeper(other: Level): Level = carry(max(unwrap(level), unwrap(other)))

  type Column = Column.T
  object Column extends Newtype[Long, Pure]:
    private[map] def at(value: Long): Column = carry(value)
    extension (column: Column) def index: Long = unwrap(column)

  type Row = Row.T
  object Row extends Newtype[Long, Pure]:
    private[map] def at(value: Long): Row = carry(value)
    extension (row: Row) def index: Long = unwrap(row)

  private[map] def across(level: Level): Long = 1L << level.within(Level.deepest).depth

  private[map] def eastward(longitude: Longitude): Double = (longitude.wrapped.inDegrees + 180.0) / 360.0

  private[map] def southward(latitude: Latitude): Double =
    val radians = toRadians(latitude.inMercator.inDegrees)
    (1.0 - log(tan(radians) + 1.0 / cos(radians)) / Pi) / 2.0

  private[map] def longitudeAt(eastward: Double): Longitude = Longitude.degrees(eastward * 360.0 - 180.0)

  private[map] def latitudeAt(southward: Double): Latitude =
    Latitude.degrees(toDegrees(atan(sinh(Pi * (1.0 - 2.0 * southward)))))

  private def index(fraction: Double, across: Long): Long =
    max(0L, min(across - 1, floor(fraction * across.toDouble).toLong))

  def containing(position: Position, level: Level): Tile =
    val count = across(level)
    Tile(
      level,
      Column.at(index(eastward(position.longitude), count)),
      Row.at(index(southward(position.latitude), count))
    )

  def covering(bounds: Bounds, level: Level): Vector[Tile] =
    bounds.halves.flatMap { half =>
      val count = across(level)
      val firstColumn = index(eastward(half.west), count)
      val lastColumn = if half.east.inDegrees >= 180.0 then count - 1 else index(eastward(half.east), count)
      val firstRow = index(southward(half.north), count)
      val lastRow = index(southward(half.south), count)
      for
        column <- (firstColumn to lastColumn).toVector
        row <- (firstRow to lastRow).toVector
      yield Tile(level, Column.at(column), Row.at(row))
    }.distinct
