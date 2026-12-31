package com.histmersion
package server

import api.kernel.SessionToken
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import kernel.boundary.json.NewtypeJson.given
import operations.registry.Authentication
import util.nonempty.NonEmptyVector
import util.settings.{Access, Forwarding}

import sttp.model.{HeaderNames, Method}
import sttp.tapir.{Codec, CodecFormat, DecodeResult}
import sttp.tapir.model.ServerRequest

import java.util.Locale

trait ServerAuthentication extends Authentication:
  def opening(request: ServerRequest): ServerAuthentication.Opening
  def keyed(request: ServerRequest): Either[Problems, ServerAuthentication.Opened]

object ServerAuthentication:
  def apply(access: Access, sessions: SessionKey): ServerAuthentication = Keyed(access, sessions)

  enum Opening:
    case Issued(opened: Opened)
    case Resumed(token: SessionToken)
    case Closed

  final case class Opened(issued: SessionKey.Issued, secure: Boolean):
    def setCookie: String =
      val attributes =
        Vector("Path=/", s"Max-Age=${issued.lifetime.seconds.toString}", "HttpOnly", "SameSite=Strict") ++
          Option.when(secure)("Secure")
      (s"${SessionKey.cookieName}=${SessionKey.Cookie.text(issued.cookie)}" +: attributes).mkString("; ")

  final private class Keyed(access: Access, sessions: SessionKey) extends ServerAuthentication:
    def principal(request: ServerRequest): Either[Problems, Principal] =
      val cookie = ServerAuthentication.cookie(request)
      val held = cookie.flatMap(sessions.open)
      val session = (cookie, held) match
        case (None, _)              => Access.Session.Absent
        case (Some(_), None)        => Access.Session.Stale
        case (Some(found), Some(_)) =>
          if token(request).exists(sessions.proves(found, _)) then Access.Session.Proven
          else Access.Session.Unproven
      admitted(request, change(request), session).map {
        case Access.Admission.Sessioned => held.getOrElse(Principal.Anonymous)
        case Access.Admission.Anonymous => Principal.Anonymous
        case Access.Admission.Keyed     => Principal.Local
        case Access.Admission.Delegated => Principal.Delegated
      }

    def reached(request: ServerRequest): Either[Problems, Unit] =
      remote(request)
        .toRight(Access.Problem.RefusedNetwork)
        .flatMap(address => access.reached(asked(request, address, change(request), Access.Session.Absent)))
        .left
        .map(NonEmptyVector.one)

    def opening(request: ServerRequest): Opening =
      ServerAuthentication.cookie(request).flatMap(sessions.resumed) match
        case Some(held) if admitted(request, Access.Change.Reads, Access.Session.Unproven).isRight =>
          Opening.Resumed(held.token)
        case _ =>
          admitted(request, Access.Change.Reads, Access.Session.Absent) match
            case Right(Access.Admission.Keyed) => Opening.Issued(Opened(sessions.issue(), secure(request)))
            case Right(Access.Admission.Anonymous | Access.Admission.Delegated | Access.Admission.Sessioned) |
                Left(_) =>
              Opening.Closed

    def keyed(request: ServerRequest): Either[Problems, Opened] =
      admitted(request, Access.Change.Writes, Access.Session.Absent).flatMap {
        case Access.Admission.Keyed => Right(Opened(sessions.issue(), secure(request)))
        case Access.Admission.Anonymous | Access.Admission.Delegated | Access.Admission.Sessioned =>
          Left(NonEmptyVector.one(Access.Problem.KeyRequired))
      }

    private def admitted(
        request: ServerRequest,
        change: Access.Change,
        session: Access.Session
    ): Either[Problems, Access.Admission] =
      remote(request)
        .toRight(NonEmptyVector.one(Access.Problem.RefusedNetwork))
        .flatMap(address => access.admit(asked(request, address, change, session)).left.map(NonEmptyVector.one))

    private def asked(
        request: ServerRequest,
        address: Access.Address,
        change: Access.Change,
        session: Access.Session
    ): Access.Request =
      Access.Request(
        address,
        forwarding = forwarding(request),
        host = request.header(HeaderNames.Host).flatMap(written),
        origin = request.header(HeaderNames.Origin).flatMap(written),
        bearer = request
          .header(HeaderNames.Authorization)
          .filter(_.startsWith("Bearer "))
          .flatMap(header => written(header.stripPrefix("Bearer ").trim)),
        change = change,
        session = session
      )

    private def secure(request: ServerRequest): Boolean =
      request.uri.scheme.exists(_.equalsIgnoreCase("https")) ||
        remote(request).exists(access.proxied(_) == Forwarding.Proxied.ByProxy) && forwardedHttps(request)

  private def change(request: ServerRequest): Access.Change =
    if request.method.is(Method.GET) || request.method.is(Method.HEAD) then Access.Change.Reads
    else Access.Change.Writes

  private def remote(request: ServerRequest): Option[Access.Address] =
    request.connectionInfo.remote
      .map(socket => socket.getAddress.getHostAddress.takeWhile(_ != '%'))
      .flatMap(written)
      .flatMap(_.address)

  def cookie(request: ServerRequest): Option[SessionKey.Cookie] =
    request
      .headers(HeaderNames.Cookie)
      .iterator
      .flatMap(_.split(';'))
      .map(_.trim)
      .collectFirst {
        case pair if pair.startsWith(s"${SessionKey.cookieName}=") =>
          SessionKey.Cookie.of(pair.stripPrefix(s"${SessionKey.cookieName}="))
      }

  private def token(request: ServerRequest): Option[SessionToken] =
    request.header(SessionToken.header).flatMap(SessionToken.read)

  private def forwardedHttps(request: ServerRequest): Boolean =
    request.headers(HeaderNames.XForwardedProto).exists(_.trim.equalsIgnoreCase("https")) ||
      request
        .headers(HeaderNames.Forwarded)
        .exists(_.toLowerCase(Locale.ROOT).split("[;,]").map(_.trim).contains("proto=https"))

  private def written(text: String): Option[Access.Written] =
    summon[Codec[String, Access.Written, CodecFormat.TextPlain]].decode(text) match
      case DecodeResult.Value(found) => Some(found)
      case _                         => None

  private def headers(request: ServerRequest, name: String): Vector[Forwarding.Header] =
    request
      .headers(name)
      .toVector
      .flatMap(text =>
        summon[Codec[String, Forwarding.Header, CodecFormat.TextPlain]].decode(text) match
          case DecodeResult.Value(found) => Some(found)
          case _                         => None
      )

  private def marking: Vector[String] =
    Vector(
      HeaderNames.Forwarded,
      HeaderNames.XForwardedFor,
      HeaderNames.XForwardedHost,
      HeaderNames.XForwardedProto,
      HeaderNames.XRealIp,
      HeaderNames.Via
    )

  def forwarding(request: ServerRequest): Forwarding =
    if marking.exists(name => request.headers(name).nonEmpty) then
      Forwarding.Marked(
        forwarded = headers(request, HeaderNames.Forwarded),
        forwardedFor = headers(request, HeaderNames.XForwardedFor),
        realIp = headers(request, HeaderNames.XRealIp)
      )
    else Forwarding.Absent
