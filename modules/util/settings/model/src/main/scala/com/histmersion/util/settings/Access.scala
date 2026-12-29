package com.histmersion
package util.settings

import domain.kernel.problem.{Outcome, Problem as KernelProblem}
import kernel.{Newtype, Secret}

import io.github.iltotore.iron.constraint.any.Pure

import java.nio.charset.StandardCharsets.UTF_8
import java.security.{MessageDigest, SecureRandom}
import java.util.Locale

final case class Access(
    trusted: Vector[Access.Network],
    authenticated: Vector[Access.Network],
    refused: Vector[Access.Network],
    proxies: Vector[Access.Network],
    hosts: Vector[Access.Written],
    origins: Vector[Access.Written],
    key: Option[Secret[Access.Written]],
    delegate: Option[Secret[Access.Written]]
):
  def admit(request: Access.Request): Either[Access.Problem, Access.Admission] =
    def opens(secret: Option[Secret[Access.Written]]): Boolean =
      request.bearer
        .zip(secret)
        .exists((offered, expected) => expected.verifies(offered)((own, other) => other.sameKey(own)))
    val keyed = opens(key)
    val delegated = !keyed && opens(delegate)
    placed(request) match
      case Left(problem) => Left(problem)
      case Right(client) =>
        if request.change == Access.Change.Writes && request.session == Access.Session.Stale then
          Left(Access.Problem.StaleSession)
        else if request.change == Access.Change.Writes && request.session == Access.Session.Unproven then
          Left(Access.Problem.ForgedRequest)
        else if keyed then Right(Access.Admission.Keyed)
        else if delegated then Right(Access.Admission.Delegated)
        else if request.bearer.isDefined then Left(Access.Problem.WrongKey)
        else if request.session == Access.Session.Proven || request.session == Access.Session.Unproven then
          Right(Access.Admission.Sessioned)
        else if client == Access.Standing.Trusted then Right(Access.Admission.Anonymous)
        else Left(Access.Problem.KeyRequired)

  def ownKey: Option[Secret[Access.Written]] =
    key.filter(secret => secret.verifies(Access.Written(""))((own, _) => !own.blank))

  def keyedBy(owner: OwnerKey, assistant: OwnerKey): Access =
    Access(
      trusted = trusted,
      authenticated = authenticated,
      refused = refused,
      proxies = proxies,
      hosts = hosts,
      origins = origins,
      key = Some(owner.secret),
      delegate = Some(assistant.secret)
    )

  def reached(request: Access.Request): Either[Access.Problem, Unit] =
    placed(request).map(_ => ())

  private def placed(request: Access.Request): Either[Access.Problem, Access.Standing] =
    standing(request).flatMap { client =>
      if request.host.isEmpty then Left(Access.Problem.MissingHost)
      else if !request.host.exists(host => host.loopbackHost || hosts.exists(_.sameHost(host))) then
        Left(Access.Problem.UnknownHost)
      else if request.change == Access.Change.Writes &&
        !request.origin.forall(origin => origin.loopbackOrigin || origins.exists(_.sameName(origin)))
      then Left(Access.Problem.ForeignOrigin)
      else Right(client)
    }

  def proxied(address: Access.Address): Forwarding.Proxied =
    if proxies.exists(_.holds(address)) then Forwarding.Proxied.ByProxy else Forwarding.Proxied.Directly

  private def listed(address: Access.Address): Either[Access.Problem, Access.Standing] =
    if refused.exists(_.holds(address)) then Left(Access.Problem.RefusedNetwork)
    else if trusted.exists(_.holds(address)) then Right(Access.Standing.Trusted)
    else if authenticated.exists(_.holds(address)) then Right(Access.Standing.NeedsKey)
    else Left(Access.Problem.RefusedNetwork)

  private def standing(request: Access.Request): Either[Access.Problem, Access.Standing] =
    listed(request.remote).flatMap { peer =>
      Forwarding.client(peer = request.remote, forwarding = request.forwarding, access = this) match
        case Forwarding.Client.Direct(_)         => Right(peer)
        case Forwarding.Client.Forwarded(client) => listed(client)
        case Forwarding.Client.Unusable(_)       => Right(Access.Standing.NeedsKey)
        case Forwarding.Client.Undeclared        => Left(Access.Problem.UndeclaredProxy)
    }

object Access:
  final case class Request(
      remote: Address,
      forwarding: Forwarding,
      host: Option[Written],
      origin: Option[Written],
      bearer: Option[Written],
      change: Change,
      session: Session
  )

  private enum Standing derives CanEqual:
    case Trusted, NeedsKey

  enum Change derives CanEqual:
    case Reads, Writes

  enum Session derives CanEqual:
    case Absent, Stale, Unproven, Proven

  enum Admission derives CanEqual:
    case Anonymous, Keyed, Delegated, Sessioned

  enum Problem extends KernelProblem derives CanEqual:
    case RefusedNetwork, UndeclaredProxy, MissingHost, UnknownHost, ForeignOrigin, KeyRequired, WrongKey,
      StaleSession, ForgedRequest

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
    def drawn(source: SecureRandom): Written =
      carry(Vector.fill(32)(source.nextInt(256)).map(byte => Integer.toHexString(byte | 256).substring(1)).mkString)

    private[settings] def firstLine(text: String): Option[Written] =
      text.linesIterator.map(_.trim).find(_.nonEmpty).map(carry)

    extension (written: Written)
      private[settings] def blank: Boolean = unwrap(written).trim.isEmpty

      private[settings] def line: String = s"${unwrap(written)}\n"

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

      private[settings] def sameHost(other: Written): Boolean =
        withoutPort(normalised(written)).stripSuffix(".") == withoutPort(normalised(other)).stripSuffix(".")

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
