package com.histmersion
package domain.catalogue.maptiles

import java.nio.{ByteBuffer, ByteOrder}
import java.nio.charset.StandardCharsets

final case class DecodedTile(layer: String, points: Vector[DecodedTile.Point])

object DecodedTile:
  final case class Point(x: Long, y: Long, properties: Map[String, String])
  final private case class Field(number: Int, bytes: Vector[Byte])

  private def integers(bytes: Vector[Byte]): Vector[Long] =
    val result = Vector.newBuilder[Long]
    var value = 0L
    var shift = 0
    bytes.foreach { byte =>
      value |= (byte & 127L) << shift
      if (byte & 128) == 0 then
        result += value
        value = 0L
        shift = 0
      else shift += 7
    }
    result.result()

  private def fields(bytes: Vector[Byte]): Vector[Field] =
    var at = 0
    def integer(): Vector[Byte] =
      val start = at
      while (bytes(at) & 128) != 0 do at += 1
      at += 1
      bytes.slice(start, at)
    val result = Vector.newBuilder[Field]
    while at < bytes.size do
      val tag = integers(integer()).head.toInt
      val value = (tag & 7) match
        case 0 => integer()
        case 1 =>
          val held = bytes.slice(at, at + 8)
          at += 8
          held
        case 2 =>
          val count = integers(integer()).head.toInt
          val held = bytes.slice(at, at + count)
          at += count
          held
        case other => throw AssertionError(s"unknown wire $other")
      result += Field(tag >>> 3, value)
    result.result()

  private def buffer(bytes: Vector[Byte]): ByteBuffer =
    val result = ByteBuffer.allocate(bytes.size)
    bytes.foreach { byte =>
      val _ = result.put(byte)
    }
    result.flip()

  private def text(bytes: Vector[Byte]): String = StandardCharsets.UTF_8.decode(buffer(bytes)).toString
  private def signed(value: Long): Long = (value >>> 1) ^ -(value & 1)

  def read(bytes: Vector[Byte]): DecodedTile =
    if bytes.isEmpty then DecodedTile("", Vector.empty)
    else
      val layer = fields(fields(bytes).head.bytes)
      val name = text(layer.find(_.number == 1).get.bytes)
      val keys = layer.filter(_.number == 3).map(f => text(f.bytes))
      val values = layer.filter(_.number == 4).map { f =>
        val value = fields(f.bytes).head
        value.number match
          case 1     => text(value.bytes)
          case 3     => buffer(value.bytes).order(ByteOrder.LITTLE_ENDIAN).getDouble().toString
          case 6     => signed(integers(value.bytes).head).toString
          case 7     => (integers(value.bytes).head != 0).toString
          case other => throw AssertionError(s"unknown value $other")
      }
      val points = layer.filter(_.number == 2).map { f =>
        val feature = fields(f.bytes)
        val tags = feature.find(_.number == 2).toVector.flatMap(t => integers(t.bytes)).map(_.toInt)
        val properties = tags.grouped(2).map(pair => keys(pair(0)) -> values(pair(1))).toMap
        val geometry = integers(feature.find(_.number == 4).get.bytes)
        Point(x = signed(geometry(1)), y = signed(geometry(2)), properties)
      }
      DecodedTile(name, points)
