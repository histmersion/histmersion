package com.histmersion
package kernel.boundary.raster

import kernel.{Newtype, Refusal}

import io.github.iltotore.iron.constraint.any.Pure
import io.github.iltotore.iron.constraint.numeric.Interval

import java.lang.Double as JDouble
import java.nio.charset.StandardCharsets

import scala.collection.mutable.ArrayBuffer

object Mvt:
  type Name = Name.T
  object Name extends Newtype[String, Pure]:
    private[raster] def text(value: Name): String = unwrap(value)

  type Key = Key.T
  object Key extends Newtype[String, Pure]:
    private[raster] def text(value: Key): String = unwrap(value)

  type Text = Text.T
  object Text extends Newtype[String, Pure]:
    private[raster] def text(value: Text): String = unwrap(value)

  type Number = Number.T
  object Number extends Newtype[Long, Pure]:
    def signed(raw: Long): Number = carry(raw)
    private[raster] def long(value: Number): Long = unwrap(value)

  type Real = Real.T
  object Real extends Newtype[Double, Pure]:
    def decimal(raw: Double): Real = carry(raw)
    private[raster] def bits(value: Real): Long = JDouble.doubleToLongBits(unwrap(value))

  enum Flag derives CanEqual:
    case Off, On

  type X = X.T
  object X extends Newtype[Int, Interval.Closed[-1073741824, 1073741823]]:
    def coordinate(raw: Int): Either[Refusal[X], X] = refine(raw)
    private[raster] def int(value: X): Int = unwrap(value)

  type Y = Y.T
  object Y extends Newtype[Int, Interval.Closed[-1073741824, 1073741823]]:
    def coordinate(raw: Int): Either[Refusal[Y], Y] = refine(raw)
    private[raster] def int(value: Y): Int = unwrap(value)

  type Command = Command.T
  object Command extends Newtype[Long, Pure]:
    private[raster] def of(value: Long): Command = carry(value)
    private[raster] def long(value: Command): Long = unwrap(value)

  type Extent = Extent.T
  object Extent extends Newtype[Int, Pure]:
    def int(value: Extent): Int = unwrap(value)

  def extent: Extent = Extent(4096)

  final case class Position(x: X, y: Y)

  enum Value derives CanEqual:
    case Text(value: Mvt.Text)
    case Integer(value: Number)
    case Real(value: Mvt.Real)
    case Flag(value: Mvt.Flag)

  enum Kind derives CanEqual:
    case Point, Line

  final case class Feature(kind: Kind, geometry: Vector[Command], properties: Vector[(Key, Value)])
  final case class Layer(name: Name, features: Vector[Feature])

  private def zigzag(value: Long): Long = (value << 1) ^ (value >> 63)

  def point(position: Position): Vector[Command] =
    Vector(Command(9L), Command.of(zigzag(X.int(position.x).toLong)), Command.of(zigzag(Y.int(position.y).toLong)))

  def lines(parts: Vector[Vector[Position]]): Vector[Command] =
    val commands = Vector.newBuilder[Command]
    var x = 0L
    var y = 0L
    parts.filter(_.size >= 2).foreach { part =>
      part.headOption.foreach { start =>
        val nextX = X.int(start.x).toLong
        val nextY = Y.int(start.y).toLong
        commands += Command(9L)
        commands += Command.of(zigzag(nextX - x))
        commands += Command.of(zigzag(nextY - y))
        x = nextX
        y = nextY
        commands += Command.of(((part.size.toLong - 1L) << 3) | 2L)
        part.drop(1).foreach { position =>
          val nextX = X.int(position.x).toLong
          val nextY = Y.int(position.y).toLong
          commands += Command.of(zigzag(nextX - x))
          commands += Command.of(zigzag(nextY - y))
          x = nextX
          y = nextY
        }
      }
    }
    commands.result()

  def tile(layers: Vector[Layer]): Vector[Byte] =
    layers.filter(_.features.nonEmpty).flatMap(layer => field(3, encode(layer)))

  private def encode(layer: Layer): Vector[Byte] =
    val properties = layer.features.flatMap(_.properties)
    val keys = properties.map(_._1).distinct
    val values = properties.map(_._2).distinct
    val keyIndex = keys.zipWithIndex.toMap
    val valueIndex = values.zipWithIndex.toMap
    val features = layer.features.flatMap { feature =>
      val tags = feature.properties.flatMap { (key, value) =>
        varint(keyIndex(key).toLong) ++ varint(valueIndex(value).toLong)
      }
      val kind = feature.kind match
        case Kind.Point => 1L
        case Kind.Line  => 2L
      val geometry = feature.geometry.flatMap(command => varint(Command.long(command)))
      field(2, field(2, tags) ++ scalar(number = 3, value = kind) ++ field(4, geometry))
    }
    scalar(number = 15, value = 2L) ++ field(1, utf8(Name.text(layer.name))) ++ features ++
      keys.flatMap(key => field(3, utf8(Key.text(key)))) ++ values.flatMap { value =>
        val encoded = value match
          case Value.Text(text)      => field(1, utf8(Text.text(text)))
          case Value.Integer(number) => scalar(number = 6, value = zigzag(Number.long(number)))
          case Value.Real(number)    =>
            val bits = Real.bits(number)
            varint((3L << 3) | 1L) ++ Vector.tabulate(8)(index => ((bits >>> (index * 8)) & 255L).toByte)
          case Value.Flag(flag) => scalar(number = 7, value = if flag == Flag.On then 1L else 0L)
        field(4, encoded)
      } ++ scalar(number = 5, value = Extent.lift.raw(extent).toLong)

  private def utf8(text: String): Vector[Byte] = text.getBytes(StandardCharsets.UTF_8).toVector

  private def field(number: Int, bytes: Vector[Byte]): Vector[Byte] =
    varint((number.toLong << 3) | 2L) ++ varint(bytes.size.toLong) ++ bytes

  private def scalar(number: Int, value: Long): Vector[Byte] = varint(number.toLong << 3) ++ varint(value)

  private def varint(value: Long): Vector[Byte] =
    val bytes = ArrayBuffer.empty[Byte]
    var remaining = value
    while (remaining & ~127L) != 0L do
      bytes += ((remaining & 127L) | 128L).toByte
      remaining >>>= 7
    bytes += remaining.toByte
    bytes.toVector
