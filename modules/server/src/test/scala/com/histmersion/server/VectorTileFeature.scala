package com.histmersion
package server

import java.nio.charset.StandardCharsets.UTF_8

import scala.annotation.tailrec

final case class VectorTileFeature(text: Map[String, String])

object VectorTileFeature:
  final private case class Field(number: Int, wire: Int, bytes: Vector[Byte])

  @tailrec private def continued(bytes: Vector[Byte], at: Int, shift: Int, value: Long): (Long, Int) =
    require(at < bytes.size && shift < 64, "truncated protobuf varint")
    val byte = bytes(at) & 255
    val next = value | ((byte & 127).toLong << shift)
    if byte < 128 then (next, at + 1) else continued(bytes, at = at + 1, shift = shift + 7, value = next)

  private def varint(bytes: Vector[Byte], at: Int): (Long, Int) = continued(bytes, at = at, shift = 0, value = 0L)

  @tailrec private def integers(bytes: Vector[Byte], at: Int, found: Vector[Long]): Vector[Long] =
    if at >= bytes.size then found
    else
      val (value, end) = varint(bytes, at)
      integers(bytes, end, found :+ value)

  @tailrec private def fields(bytes: Vector[Byte], at: Int, found: Vector[Field]): Vector[Field] =
    if at >= bytes.size then found
    else
      val (tag, start) = varint(bytes, at)
      val wire = (tag & 7).toInt
      val (payload, end) = wire match
        case 0 => (start, varint(bytes, start)._2)
        case 1 => (start, start + 8)
        case 2 =>
          val (size, first) = varint(bytes, start)
          (first, first + size.toInt)
        case 5 => (start, start + 4)
        case _ => throw IllegalArgumentException(s"unsupported protobuf wire type $wire")
      require(end <= bytes.size, "truncated protobuf field")
      fields(bytes, end, found :+ Field(number = (tag >>> 3).toInt, wire = wire, bytes = bytes.slice(payload, end)))

  private def messages(bytes: Vector[Byte], number: Int): Vector[Vector[Byte]] =
    fields(bytes, 0, Vector.empty).collect { case Field(`number`, 2, payload) => payload }

  private def text(bytes: Vector[Byte]): String = String(bytes.toArray, UTF_8)

  def decoded(tile: Vector[Byte]): Vector[VectorTileFeature] =
    messages(tile, 3).flatMap { layer =>
      val keys = messages(layer, 3).map(text)
      val values = messages(layer, 4).map(value => messages(value, 1).headOption.map(text))
      messages(layer, 2).map { feature =>
        val tags = messages(feature, 2).flatMap(packed => integers(packed, 0, Vector.empty))
        VectorTileFeature(
          tags
            .grouped(2)
            .collect { case Vector(key, value) => keys(key.toInt) -> values(value.toInt) }
            .collect { case (key, Some(value)) => key -> value }
            .toMap
        )
      }
    }
