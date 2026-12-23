package com.histmersion.util.http

import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure

type Address = Address.T

object Address extends Newtype[Vector[Byte], Pure]:
  def of(bytes: Vector[Byte]): Address = carry(bytes)

  extension (address: Address)
    private[http] def octets: Array[Byte]^ = unwrap(address).toArray

    def reach: Reach =
      val bytes = unwrap(address).map(_ & 0xff)
      bytes.length match
        case 4  => v4(bytes)
        case 16 => v6(bytes)
        case _  => Reach.Internal

  enum Reach derives CanEqual:
    case Public, Internal

  private def v4(octets: Vector[Int]): Reach =
    val (a, b, c, d) = (octets(0), octets(1), octets(2), octets(3))
    val internal =
      a == 0 || a == 10 || a == 127 || a >= 224 ||
        (a == 100 && b >= 64 && b <= 127) ||
        (a == 169 && b == 254) ||
        (a == 172 && b >= 16 && b <= 31) ||
        (a == 192 && b == 0 && c == 0) ||
        (a == 192 && b == 0 && c == 2) ||
        (a == 192 && b == 168) ||
        (a == 198 && (b == 18 || b == 19)) ||
        (a == 198 && b == 51 && c == 100) ||
        (a == 203 && b == 0 && c == 113) ||
        (a == 255 && b == 255 && c == 255 && d == 255)
    if internal then Reach.Internal else Reach.Public

  private def v6(bytes: Vector[Int]): Reach =
    val zeroPrefix = bytes.take(10).forall(_ == 0)
    val mapped = zeroPrefix && bytes(10) == 0xff && bytes(11) == 0xff
    val translated = bytes(0) == 0x00 && bytes(1) == 0x64 && bytes(2) == 0xff && bytes(3) == 0x9b &&
      bytes.slice(4, 12).forall(_ == 0)
    if mapped || translated then v4(bytes.slice(12, 16))
    else if zeroPrefix && bytes(10) == 0 && bytes(11) == 0 then Reach.Internal
    else if bytes(0) == 0x20 && bytes(1) == 0x02 then v4(bytes.slice(2, 6))
    else if bytes(0) == 0x20 && bytes(1) == 0x01 && bytes(2) == 0x00 && bytes(3) == 0x00 then Reach.Internal
    else if bytes(0) == 0x01 && bytes(1) == 0x00 && bytes.slice(2, 8).forall(_ == 0) then Reach.Internal
    else if bytes(0) == 0xfe && (bytes(1) & 0xc0) == 0xc0 then Reach.Internal
    else if (bytes(0) & 0xfe) == 0xfc then Reach.Internal
    else if bytes(0) == 0xfe && (bytes(1) & 0xc0) == 0x80 then Reach.Internal
    else if bytes(0) == 0xff then Reach.Internal
    else if bytes(0) == 0x20 && bytes(1) == 0x01 && bytes(2) == 0x0d && bytes(3) == 0xb8 then Reach.Internal
    else Reach.Public
