package com.histmersion
package util.plugins

import scala.annotation.tailrec

object SpiSurface:
  private enum Constant derives CanEqual:
    case Text(value: String)
    case Reference(index: Int)
    case Other

  def of(bytes: Vector[Byte]): Vector[String] =
    var offset = 0
    def octet(): Int =
      val next = bytes(offset).toInt & 255
      offset += 1
      next
    def short(): Int = (octet() << 8) | octet()
    def int(): Int = (short() << 16) | short()
    def take(length: Int): Vector[Byte] =
      require(length >= 0 && length <= bytes.size - offset)
      val result = bytes.slice(offset, offset + length)
      offset += length
      result
    def utf(): String =
      val encoded = take(short())
      var position = 0
      def next(): Int =
        val value = encoded(position).toInt & 255
        position += 1
        value
      val result = Vector.newBuilder[Char]
      while position < encoded.size do
        val first = next()
        val character =
          if first < 128 then first
          else if (first & 224) == 192 then ((first & 31) << 6) | (next() & 63)
          else if (first & 240) == 224 then ((first & 15) << 12) | ((next() & 63) << 6) | (next() & 63)
          else throw IllegalArgumentException("invalid modified UTF-8")
        val _ = result.addOne(character.toChar)
      result.result().mkString

    require(int() == 0xcafebabe)
    val _ = short()
    val _ = short()
    val size = short()
    @tailrec def pool(index: Int, entries: Vector[Constant]): Vector[Constant] =
      if index >= size then entries
      else
        octet() match
          case 1                                  => pool(index + 1, entries :+ Constant.Text(utf()))
          case 7 | 8 | 16 | 19 | 20               => pool(index + 1, entries :+ Constant.Reference(short()))
          case 3 | 4 | 9 | 10 | 11 | 12 | 17 | 18 =>
            val _ = take(4)
            pool(index + 1, entries :+ Constant.Other)
          case 5 | 6 =>
            val _ = take(8)
            pool(index + 2, entries :+ Constant.Other :+ Constant.Other)
          case 15 =>
            val _ = take(3)
            pool(index + 1, entries :+ Constant.Other)
          case tag => throw IllegalArgumentException(s"unknown classfile constant $tag")
    val constants = pool(1, Vector(Constant.Other))
    def text(index: Int): String = constants(index) match
      case Constant.Text(value)       => value
      case Constant.Reference(target) => text(target)
      case Constant.Other             => throw IllegalArgumentException(s"not a text constant $index")
    def attributes(): Vector[String] =
      Vector
        .fill(short()) {
          val name = text(short())
          val length = int()
          require(length >= 0 && length <= bytes.size - offset)
          val end = offset + length
          val result = name match
            case "Signature"  => Some(s"signature ${text(short())}")
            case "Exceptions" => Some(Vector.fill(short())(text(short())).mkString("throws ", ",", ""))
            case _            => None
          require(offset <= end)
          offset = end
          result
        }
        .flatten
        .sorted
    def members(kind: String): Vector[String] =
      Vector
        .fill(short()) {
          val access = short()
          val name = text(short())
          val descriptor = text(short())
          val extra = attributes()
          Option.when((access & 5) != 0)(s"$kind $access $name $descriptor ${extra.mkString(" ")}".trim)
        }
        .flatten
    val access = short()
    val name = text(short())
    val parentIndex = short()
    val parent = if parentIndex == 0 then "" else text(parentIndex)
    val parents = Vector.fill(short())(text(short()))
    val fields = members("field")
    val methods = members("method")
    val extra = attributes()
    if (access & 1) == 0 || name.contains("$anon") then Vector.empty
    else
      Vector(
        s"class $access $name $parent ${parents.mkString(",")} ${extra.mkString(" ")}".trim
      ) ++ fields.sorted ++ methods.sorted
