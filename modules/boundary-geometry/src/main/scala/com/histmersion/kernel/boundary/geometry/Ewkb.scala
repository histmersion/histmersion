package com.histmersion
package kernel.boundary.geometry

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import java.awt.geom.{AffineTransform, Area, Path2D, PathIterator}
import java.nio.{ByteBuffer, ByteOrder, DoubleBuffer}
import java.util.HexFormat

import scala.util.Try

object Ewkb:
  type Hex = Hex.T
  object Hex extends Newtype[String, Pure]:
    private[geometry] def of(value: String): Hex = carry(value)
    def text(value: Hex): String = unwrap(value)

  type Coordinate = Coordinate.T
  object Coordinate extends Newtype[Double, Pure]:
    def of(value: Double): Coordinate = carry(value)
    def number(value: Coordinate): Double = unwrap(value)

  final case class Position(x: Coordinate, y: Coordinate) derives CanEqual

  enum Geometry derives CanEqual:
    case Point(position: Position)
    case LineString(positions: Vector[Position])
    case Polygon(rings: Vector[Vector[Position]])
    case MultiPoint(points: Vector[Position])
    case MultiLineString(lines: Vector[Vector[Position]])
    case MultiPolygon(polygons: Vector[Vector[Vector[Position]]])
    case Collection(geometries: Vector[Geometry])

  type Ratio = Ratio.T
  object Ratio extends Newtype[Double, Pure]:
    private[Ewkb] def of(value: Double): T = carry(value)

  object Geometry:
    def overlap(one: Geometry, other: Geometry): Option[Ratio] =
      val first = areaOf(one)
      val second = areaOf(other)
      if measure(first) <= 0.0 || measure(second) <= 0.0 then None
      else
        val intersection = Area(first)
        intersection.intersect(second)
        val union = Area(first)
        union.add(second)
        Some(Ratio.of(measure(intersection) / measure(union)))

    private def areaOf(value: Geometry): Area = value match
      case Geometry.Polygon(rings) =>
        val path = Path2D.Double(Path2D.WIND_EVEN_ODD)
        rings.foreach { ring =>
          ring.headOption.foreach { start =>
            path.moveTo(Coordinate.number(start.x), Coordinate.number(start.y))
            ring.drop(1).foreach(point => path.lineTo(Coordinate.number(point.x), Coordinate.number(point.y)))
            path.closePath()
          }
        }
        Area(path)
      case Geometry.MultiPolygon(polygons) =>
        val result = Area()
        polygons.foreach(polygon => result.add(areaOf(Geometry.Polygon(polygon))))
        result
      case Geometry.Collection(values) =>
        val result = Area()
        values.foreach(value => result.add(areaOf(value)))
        result
      case Geometry.Point(_) | Geometry.LineString(_) | Geometry.MultiPoint(_) | Geometry.MultiLineString(_) => Area()

    private def measure(value: Area): Double =
      val iterator = value.getPathIterator(AffineTransform())
      val coordinates = DoubleBuffer.allocate(6).array()
      var firstX = 0.0
      var firstY = 0.0
      var previousX = 0.0
      var previousY = 0.0
      var sum = 0.0
      while !iterator.isDone do
        iterator.currentSegment(coordinates) match
          case PathIterator.SEG_MOVETO =>
            firstX = coordinates(0)
            firstY = coordinates(1)
            previousX = firstX
            previousY = firstY
          case PathIterator.SEG_LINETO =>
            sum += previousX * coordinates(1) - coordinates(0) * previousY
            previousX = coordinates(0)
            previousY = coordinates(1)
          case PathIterator.SEG_CLOSE => sum += previousX * firstY - firstX * previousY
          case _                      => throw IllegalStateException("polygon area contains a curved segment")
        iterator.next()
      sum.abs / 2.0

  private def integer(value: Int): Vector[Byte] =
    ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(value).array().toVector

  private def position(value: Position): Vector[Byte] =
    Vector(value.x, value.y).flatMap { coordinate =>
      val number = Coordinate.number(coordinate)
      require(number.isFinite)
      ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putDouble(number).array().toVector
    }

  private def sequence[A](values: Vector[A])(encode: A => Vector[Byte]): Vector[Byte] =
    integer(values.size) ++ values.flatMap(encode)

  private def encoded(geometry: Geometry, root: Boolean): Vector[Byte] =
    val (kind, body) = geometry match
      case Geometry.Point(value)       => 1 -> position(value)
      case Geometry.LineString(values) => 2 -> sequence(values)(position)
      case Geometry.Polygon(values)    => 3 -> sequence(values)(sequence(_)(position))
      case Geometry.MultiPoint(values) => 4 -> sequence(values)(value => encoded(Geometry.Point(value), root = false))
      case Geometry.MultiLineString(values) =>
        5 -> sequence(values)(value => encoded(Geometry.LineString(value), root = false))
      case Geometry.MultiPolygon(values) =>
        6 -> sequence(values)(value => encoded(Geometry.Polygon(value), root = false))
      case Geometry.Collection(values) => 7 -> sequence(values)(encoded(_, root = false))
    Vector(1.toByte) ++ integer(kind | (if root then 0x20000000 else 0)) ++
      (if root then integer(4326) else Vector.empty) ++ body

  def write(geometry: Geometry): Option[Hex] =
    Try(Hex.of(encoded(geometry, root = true).map(HexFormat.of().toHexDigits(_)).mkString)).toOption

  def read(value: Hex): Option[Geometry] =
    Try {
      val bytes = ByteBuffer.wrap(HexFormat.of().parseHex(Hex.text(value)))
      val geometry = decoded(bytes)
      require(!bytes.hasRemaining)
      geometry
    }.toOption

  private def decoded(bytes: ByteBuffer): Geometry =
    val endian = bytes.get()
    require(endian == 0.toByte || endian == 1.toByte)
    bytes.order(if endian == 1.toByte then ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN)
    val header = bytes.getInt()
    require((header & 0xc0000000) == 0)
    if (header & 0x20000000) != 0 then require(bytes.getInt() == 4326)
    val kind = header & ~0x20000000
    def position(): Position =
      val x = bytes.getDouble()
      val y = bytes.getDouble()
      require(x.isFinite && y.isFinite)
      Position(x = Coordinate.of(x), y = Coordinate.of(y))
    def sequence[A](read: () => A): Vector[A] =
      val count = bytes.getInt()
      require(count >= 0 && count <= bytes.remaining())
      Vector.fill(count)(read())
    kind match
      case 1 => Geometry.Point(position())
      case 2 => Geometry.LineString(sequence(() => position()))
      case 3 => Geometry.Polygon(sequence(() => sequence(() => position())))
      case 4 =>
        Geometry.MultiPoint(
          sequence(() =>
            decoded(bytes) match
              case Geometry.Point(value) => value
              case Geometry.LineString(_) | Geometry.Polygon(_) | Geometry.MultiPoint(_) | Geometry.MultiLineString(_) |
                  Geometry.MultiPolygon(_) | Geometry.Collection(_) =>
                throw IllegalArgumentException("expected point")
          )
        )
      case 5 =>
        Geometry.MultiLineString(
          sequence(() =>
            decoded(bytes) match
              case Geometry.LineString(value) => value
              case Geometry.Point(_) | Geometry.Polygon(_) | Geometry.MultiPoint(_) | Geometry.MultiLineString(_) |
                  Geometry.MultiPolygon(_) | Geometry.Collection(_) =>
                throw IllegalArgumentException("expected line")
          )
        )
      case 6 =>
        Geometry.MultiPolygon(
          sequence(() =>
            decoded(bytes) match
              case Geometry.Polygon(value) => value
              case Geometry.Point(_) | Geometry.LineString(_) | Geometry.MultiPoint(_) | Geometry.MultiLineString(_) |
                  Geometry.MultiPolygon(_) | Geometry.Collection(_) =>
                throw IllegalArgumentException("expected polygon")
          )
        )
      case 7 => Geometry.Collection(sequence(() => decoded(bytes)))
      case _ => throw IllegalArgumentException("unknown EWKB geometry")
