package com.histmersion.util.settings

import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure
import java.util.Locale
import scala.annotation.tailrec
import scala.util.matching.Regex

enum Forwarding derives CanEqual:
  case Absent
  case Marked(
      forwarded: Vector[Forwarding.Header],
      forwardedFor: Vector[Forwarding.Header],
      realIp: Vector[Forwarding.Header]
  )

object Forwarding:
  enum Client derives CanEqual:
    case Direct(peer: Access.Address)
    case Forwarded(client: Access.Address)
    case Unusable(fault: Fault)
    case Undeclared

  enum Fault derives CanEqual:
    case Absent, Malformed, Hidden, TooLong, Conflicting

  enum Hop derives CanEqual:
    case Address(address: Access.Address)
    case Hidden

  final case class Chain private (hops: Vector[Hop]) derives CanEqual:
    def client(access: Access): Either[Fault, Access.Address] =
      @tailrec def walk(at: Int): Either[Fault, Access.Address] =
        hops(at) match
          case Hop.Hidden                                                                   => Left(Fault.Hidden)
          case Hop.Address(address) if at > 0 && access.proxied(address) == Proxied.ByProxy => walk(at - 1)
          case Hop.Address(address)                                                         => Right(address)
      walk(hops.size - 1)

  object Chain:
    private def longest: Int = 16

    def of(hops: Vector[Hop]): Either[Fault, Chain] =
      if hops.isEmpty then Left(Fault.Malformed)
      else if hops.size > longest then Left(Fault.TooLong)
      else Right(Chain(hops))

  enum Proxied derives CanEqual:
    case ByProxy, Directly

  def client(peer: Access.Address, forwarding: Forwarding, access: Access): Client =
    forwarding match
      case Absent                                  => Client.Direct(peer)
      case Marked(forwarded, forwardedFor, realIp) =>
        if access.proxied(peer) == Proxied.ByProxy then
          reported(Header.chains(forwarded = forwarded, forwardedFor = forwardedFor, realIp = realIp), access)
        else Client.Undeclared

  private def reported(chains: Vector[Either[Fault, Chain]], access: Access): Client =
    val clients = chains.map(_.flatMap(_.client(access)))
    clients.collectFirst { case Left(fault) => fault } match
      case Some(fault) => Client.Unusable(fault)
      case None        =>
        clients.collect { case Right(address) => address } match
          case Vector() => Client.Unusable(Fault.Absent)
          case first +: others if others.forall(o => o == first || access.proxied(o) == Proxied.ByProxy) =>
            Client.Forwarded(first)
          case _ => Client.Unusable(Fault.Conflicting)

  type Header = Header.T
  object Header extends Newtype[String, Pure]:
    def chains(
        forwarded: Vector[Header],
        forwardedFor: Vector[Header],
        realIp: Vector[Header]
    ): Vector[Either[Fault, Chain]] =
      Vector(ofForwarded(forwarded), ofForwardedFor(forwardedFor), ofRealIp(realIp)).flatten

    def ofForwarded(values: Vector[Header]): Option[Either[Fault, Chain]] =
      if values.isEmpty then None
      else
        split(joined(values), ',').flatMap(elements => traverse(elements)(forOf)) match
          case Left(fault)                           => Some(Left(fault))
          case Right(fors) if fors.forall(_.isEmpty) => None
          case Right(fors)                           =>
            Some(traverse(fors)(_.fold[Either[Fault, Hop]](Right(Hop.Hidden))(node)).flatMap(Chain.of))

    def ofForwardedFor(values: Vector[Header]): Option[Either[Fault, Chain]] =
      Option.when(values.nonEmpty)(
        split(joined(values), ',').flatMap(entries => traverse(entries)(node)).flatMap(Chain.of)
      )

    def ofRealIp(values: Vector[Header]): Option[Either[Fault, Chain]] =
      values match
        case Vector()    => None
        case Vector(one) =>
          Some(split(unwrap(one), ',').flatMap {
            case Vector(single) => node(single).flatMap(hop => Chain.of(Vector(hop)))
            case _              => Left(Fault.Malformed)
          })
        case _ => Some(Left(Fault.Malformed))

    private def token: Regex = """[!#$%&'*+.^_`|~0-9A-Za-z-]+""".r
    private def obfuscated: Regex = """_[A-Za-z0-9._-]+""".r
    private def digits: Regex = """\d{1,5}""".r
    private def quotedContent: Regex = """(?:[^"\\]|\\.)*""".r
    private def escaped: Regex = """\\(.)""".r

    private enum Quoting derives CanEqual:
      case Outside, Inside

    private def joined(values: Vector[Header]): String = values.map(value => unwrap(value)).mkString(",")

    private def node(raw: String): Either[Fault, Hop] =
      unquoted(raw.trim).flatMap { text =>
        if text.equalsIgnoreCase("unknown") then Right(Hop.Hidden)
        else if text.startsWith("_") then Either.cond(obfuscated.matches(text), Hop.Hidden, Fault.Malformed)
        else address(text).map(Hop.Address(_)).toRight(Fault.Malformed)
      }

    private def forOf(element: String): Either[Fault, Option[String]] =
      split(element, ';').flatMap { parts =>
        val pairs = parts.map(_.trim).filter(_.nonEmpty)
        if pairs.isEmpty then Left(Fault.Malformed)
        else
          traverse(pairs)(pair).flatMap { named =>
            named.collect { case ("for", value) => value } match
              case Vector()      => Right(None)
              case Vector(value) => Right(Some(value))
              case _             => Left(Fault.Malformed)
          }
      }

    private def pair(text: String): Either[Fault, (String, String)] =
      val at = text.indexOf('=')
      val name = if at > 0 then text.take(at).trim else ""
      Either.cond(token.matches(name), name.toLowerCase(Locale.ROOT) -> text.drop(at + 1).trim, Fault.Malformed)

    private def unquoted(text: String): Either[Fault, String] =
      if !text.startsWith("\"") then Either.cond(!text.exists(c => c == '"' || c == '\\'), text, Fault.Malformed)
      else
        val inner = text.drop(1).dropRight(1)
        Either.cond(
          text.length >= 2 && text.endsWith("\"") && quotedContent.matches(inner),
          escaped.replaceAllIn(inner, found => Regex.quoteReplacement(found.subgroups.mkString)).trim,
          Fault.Malformed
        )

    private def literal(text: String): Option[Access.Address] =
      Access.Written.lift.carried(carry(text)).address

    private def address(text: String): Option[Access.Address] =
      if text.startsWith("[") then
        text.indexOf(']') match
          case -1    => None
          case close =>
            val inside = text.substring(1, close)
            val rest = text.substring(close + 1)
            literal(inside).filter(_ => inside.contains(':') && (rest.isEmpty || portSuffix(rest)))
      else
        text.count(_ == ':') match
          case 0 => literal(text)
          case 1 =>
            val at = text.indexOf(':')
            literal(text.take(at)).filter(_ => portSuffix(text.drop(at)))
          case _ => literal(text)

    private def portSuffix(text: String): Boolean =
      text.startsWith(":") && {
        val port = text.drop(1)
        obfuscated.matches(port) || digits.matches(port)
      }

    private def split(text: String, separator: Char): Either[Fault, Vector[String]] =
      @tailrec def loop(at: Int, start: Int, quoting: Quoting, parts: Vector[String]): Either[Fault, Vector[String]] =
        if at >= text.length then
          if quoting == Quoting.Inside then Left(Fault.Malformed) else Right(parts :+ text.substring(start))
        else
          (text.charAt(at), quoting) match
            case ('"', Quoting.Outside) =>
              loop(at = at + 1, start = start, quoting = Quoting.Inside, parts = parts)
            case ('"', Quoting.Inside) =>
              loop(at = at + 1, start = start, quoting = Quoting.Outside, parts = parts)
            case ('\\', Quoting.Inside) => loop(at = at + 2, start = start, quoting = quoting, parts = parts)
            case (c, Quoting.Outside) if c == separator =>
              loop(at = at + 1, start = at + 1, quoting = quoting, parts = parts :+ text.substring(start, at))
            case _ => loop(at = at + 1, start = start, quoting = quoting, parts = parts)
      loop(at = 0, start = 0, quoting = Quoting.Outside, parts = Vector.empty)

    private def traverse[A, B](items: Vector[A])(each: A => Either[Fault, B]): Either[Fault, Vector[B]] =
      @tailrec def loop(rest: List[A], done: Vector[B]): Either[Fault, Vector[B]] =
        rest match
          case Nil          => Right(done)
          case head :: tail =>
            each(head) match
              case Left(fault)  => Left(fault)
              case Right(value) => loop(tail, done :+ value)
      loop(items.toList, Vector.empty)
