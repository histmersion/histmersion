package com.histmersion
package util.access

import java.net.{Inet4Address, InetAddress}

import scala.util.Try

final case class Cidr private (family: Cidr.Family, first: BigInt, prefix: Int) derives CanEqual:
  import Cidr.{numbered, render}

  def last: BigInt = first + (BigInt(1) << (family.bits - prefix)) - 1

  def holds(address: InetAddress): Boolean =
    val (f, n) = numbered(address)
    f == family && n >= first && n <= last

  override def toString: String = s"${render(family, first)}/$prefix"

object Cidr:
  enum Family(val bits: Int) derives CanEqual:
    case V4 extends Family(32)
    case V6 extends Family(128)

  val everything: List[Cidr] = List(Cidr(Family.V4, BigInt(0), 0), Cidr(Family.V6, BigInt(0), 0))

  val loopback: List[Cidr] = List(Cidr(Family.V4, BigInt(127) << 24, 8), Cidr(Family.V6, BigInt(1), 128))

  private val Dotted = """(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3})""".r
  private val Colons = """[0-9A-Fa-f:.]*:[0-9A-Fa-f:.]*""".r

  def parse(text: String): Option[Cidr] =
    val trimmed = text.trim.stripPrefix("[").replace("]", "")
    val (address, bits) = trimmed.split('/') match
      case Array(a)    => (a, None)
      case Array(a, p) => (a, Some(p))
      case _           => ("", None)
    for
      found <- literal(address)
      (family, number) = numbered(found)
      prefix <- bits.fold(Option(family.bits))(p => p.toIntOption.filter(n => n >= 0 && n <= family.bits))
    yield
      val host = (BigInt(1) << (family.bits - prefix)) - 1
      Cidr(family, number &~ host, prefix)

  def literal(text: String): Option[InetAddress] = text match
    case Dotted(a, b, c, d) =>
      val octets = List(a, b, c, d).map(_.toInt)
      Option.when(octets.forall(_ <= 255))(InetAddress.getByAddress(octets.map(_.toByte).toArray))
    // a text with a colon is only ever parsed as an IPv6 literal, never looked up; `::ffff:a.b.c.d` comes back as the
    // IPv4 address it maps
    case Colons() if !text.contains('%') => Try(InetAddress.getByName(text)).toOption
    case _                               => None

  def numbered(address: InetAddress): (Family, BigInt) =
    val bytes = address.getAddress
    if address.isInstanceOf[Inet4Address] then (Family.V4, BigInt(1, bytes))
    else if bytes.startsWith(MappedPrefix) then (Family.V4, BigInt(1, bytes.drop(MappedPrefix.length)))
    else (Family.V6, BigInt(1, bytes))

  private val MappedPrefix: Array[Byte] = Array.fill[Byte](10)(0) ++ Array[Byte](-1, -1)

  def sameAddress(a: InetAddress, b: InetAddress): Boolean = numbered(a) == numbered(b)

  private def render(family: Family, number: BigInt): String =
    val bytes = number.toByteArray.reverse.padTo(family.bits / 8, 0.toByte).take(family.bits / 8).reverse
    val text = InetAddress.getByAddress(bytes).getHostAddress
    if family == Family.V6 then compressed(text) else text

  private def compressed(full: String): String =
    val groups = full.split(':').toVector.map(g => g.dropWhile(_ == '0').padTo(1, '0'))
    def zerosFrom(i: Int): Int = groups.drop(i).takeWhile(_ == "0").size
    @scala.annotation.tailrec
    def longest(i: Int, start: Int, length: Int): (Int, Int) =
      if i >= groups.size then (start, length)
      else
        val here = zerosFrom(i)
        if here > length then longest(i + here.max(1), i, here) else longest(i + here.max(1), start, length)
    longest(0, 0, 0) match
      case (start, length) if length > 1 =>
        s"${groups.take(start).mkString(":")}::${groups.drop(start + length).mkString(":")}"
      case _ => groups.mkString(":")
