package com.histmersion.util.settings

import com.histmersion.domain.kernel.problem.{Outcome, Problem as KernelProblem}
import com.histmersion.kernel.{Newtype, Secret}
import io.github.iltotore.iron.constraint.any.Pure
import java.nio.charset.StandardCharsets.UTF_8
import java.security.MessageDigest
import java.util.Locale

final case class Access(
    trusted: Vector[Access.Network],
    authenticated: Vector[Access.Network],
    refused: Vector[Access.Network],
    hosts: Vector[Access.Written],
    origins: Vector[Access.Written],
    key: Option[Secret[Access.Written]]
):
  def admit(request: Access.Request): Either[Access.Problem, Access.Admission] =
    val keyed =
      request.bearer
        .zip(key)
        .exists((offered, expected) => expected.verifies(offered)((own, other) => other.sameKey(own)))
    if refused.exists(_.holds(request.remote)) then Left(Access.Problem.RefusedNetwork)
    else if !request.host.forall(host => host.loopbackHost || hosts.exists(_.sameName(host))) then
      Left(Access.Problem.UnknownHost)
    else if request.change == Access.Change.Writes &&
      !request.origin.forall(origin => origin.loopbackOrigin || origins.exists(_.sameName(origin)))
    then Left(Access.Problem.ForeignOrigin)
    else if keyed then Right(Access.Admission.Keyed)
    else if request.bearer.isDefined then Left(Access.Problem.WrongKey)
    else if trusted.exists(_.holds(request.remote)) then Right(Access.Admission.Trusted)
    else if authenticated.exists(_.holds(request.remote)) then Left(Access.Problem.KeyRequired)
    else Left(Access.Problem.RefusedNetwork)

object Access:
  final case class Request(
      remote: Address,
      host: Option[Written],
      origin: Option[Written],
      bearer: Option[Written],
      change: Change
  )

  enum Change derives CanEqual:
    case Reads, Writes

  enum Admission derives CanEqual:
    case Trusted, Keyed

  enum Problem extends KernelProblem derives CanEqual:
    case RefusedNetwork, UnknownHost, ForeignOrigin, KeyRequired, WrongKey

    def outcome: Outcome = Outcome.Refused

  final case class Address private[settings] (private[settings] val octets: Vector[Int]) derives CanEqual

  final case class Network private[settings] (address: Address, private[settings] val prefix: Int) derives CanEqual:
    private[settings] def holds(candidate: Address): Boolean =
      address.octets.zip(candidate.octets).zipWithIndex.forall { case ((own, their), index) =>
        val bits = (prefix - index * 8).max(0).min(8)
        val mask = (255 << (8 - bits)) & 255
        (own & mask) == (their & mask)
      }

  type Written = Written.T
  object Written extends Newtype[String, Pure]:
    extension (written: Written)
      def address: Option[Address] =
        val text = unwrap(written).trim.stripPrefix("[").stripSuffix("]")
        if text.contains(':') then six(text).map(Address(_)) else four(text).map(octets => Address(mapped ++ octets))

      def network: Option[Network] =
        unwrap(written).trim.split('/').toVector match
          case Vector(address)       => carry(address).address.map(found => Network(found, 128))
          case Vector(address, bits) =>
            for
              found <- carry(address).address
              stated <- bits.trim.toIntOption
              prefix = if address.contains(':') then stated else stated + 96
              if stated >= 0 && prefix <= 128
            yield Network(found, prefix)
          case _ => None

      private[settings] def sameName(other: Written): Boolean = normalised(written) == normalised(other)

      private[settings] def sameKey(expected: Written): Boolean =
        unwrap(expected).nonEmpty &&
          MessageDigest.isEqual(unwrap(written).getBytes(UTF_8), unwrap(expected).getBytes(UTF_8))

      private[settings] def loopbackHost: Boolean =
        val name = withoutPort(normalised(written))
        name == "localhost" || name.endsWith(".localhost") || loopbackAddress(name)

      private[settings] def loopbackOrigin: Boolean =
        val text = normalised(written)
        val authority = text.indexOf("://") match
          case -1     => text
          case scheme => text.drop(scheme + 3)
        carry(authority).loopbackHost

    private def normalised(written: Written): String =
      unwrap(written).trim.toLowerCase(Locale.ROOT).stripSuffix("/").stripSuffix(".")

    private def loopbackAddress(name: String): Boolean =
      carry(name).address.exists(found =>
        Vector("127.0.0.0/8", "::1/128").flatMap(text => carry(text).network).exists(_.holds(found))
      )

    private def withoutPort(text: String): String =
      if text.startsWith("[") then text.takeWhile(_ != ']').stripPrefix("[")
      else if text.count(_ == ':') == 1 then text.takeWhile(_ != ':')
      else text

    private def mapped: Vector[Int] = Vector.fill(10)(0) ++ Vector(255, 255)

    private def four(text: String): Option[Vector[Int]] =
      val parts = text.split('.').toVector
      val octets = parts.flatMap(part => Option.when(part.nonEmpty && part.length <= 3)(part).flatMap(_.toIntOption))
      Option.when(parts.length == 4 && octets.length == 4 && octets.forall(octet => octet >= 0 && octet <= 255))(
        octets
      )

    private def groups(half: String): Option[Vector[Int]] =
      if half.isEmpty then Some(Vector.empty)
      else
        val parts = half.split(':').toVector
        val parsed = parts.zipWithIndex.map { (part, index) =>
          if part.contains('.') && index == parts.length - 1 then
            four(part).map(octets => Vector((octets(0) << 8) | octets(1), (octets(2) << 8) | octets(3)))
          else
            Option
              .when(part.nonEmpty && part.length <= 4 && part.forall(Character.digit(_, 16) >= 0))(part)
              .map(hex => Vector(Integer.parseInt(hex, 16)))
        }
        Option.when(parsed.forall(_.isDefined))(parsed.flatten.flatten)

    private def six(text: String): Option[Vector[Int]] =
      val words = text.split("::", -1).toVector match
        case Vector(whole)      => groups(whole).filter(_.length == 8)
        case Vector(head, tail) =>
          for
            front <- groups(head)
            back <- groups(tail)
            if front.length + back.length < 8
          yield front ++ Vector.fill(8 - front.length - back.length)(0) ++ back
        case _ => None
      words.map(_.flatMap(word => Vector(word >> 8, word & 255)))
