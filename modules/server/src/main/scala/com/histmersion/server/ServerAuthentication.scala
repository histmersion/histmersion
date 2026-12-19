package com.histmersion.server

import com.histmersion.api.kernel.SessionToken
import com.histmersion.domain.kernel.principal.Principal
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.kernel.boundary.json.NewtypeJson.given
import com.histmersion.operations.registry.Authentication
import com.histmersion.util.nonempty.NonEmptyVector
import com.histmersion.util.settings.{Access, Forwarding}
import java.util.Locale
import sttp.model.{HeaderNames, Method}
import sttp.tapir.{Codec, CodecFormat, DecodeResult}
import sttp.tapir.model.ServerRequest

final class ServerAuthentication(access: Access, sessions: SessionKey) extends Authentication:
  def principal(request: ServerRequest): Either[Problems, Principal] =
    val change = ServerAuthentication.change(request)
    val cookie = ServerAuthentication.cookie(request)
    val held = cookie.flatMap(sessions.open)
    val session = (cookie, held) match
      case (None, _)              => Access.Session.Absent
      case (Some(_), None)        => Access.Session.Stale
      case (Some(found), Some(_)) =>
        if ServerAuthentication.token(request).exists(sessions.proves(found, _)) then Access.Session.Proven
        else Access.Session.Unproven
    admitted(request, change, session).map {
      case Access.Admission.Sessioned => held.getOrElse(Principal.Local)
      case Access.Admission.Trusted   => Principal.Local
      case Access.Admission.Keyed     => Principal.Local
    }

  def reached(request: ServerRequest): Either[Problems, Unit] =
    ServerAuthentication
      .remote(request)
      .toRight(Access.Problem.RefusedNetwork)
      .flatMap(address =>
        access.reached(asked(request, address, ServerAuthentication.change(request), Access.Session.Absent))
      )
      .left
      .map(NonEmptyVector.one)

  def opening(request: ServerRequest): ServerAuthentication.Opening =
    ServerAuthentication.cookie(request).flatMap(sessions.resumed) match
      case Some(held) if admitted(request, Access.Change.Reads, Access.Session.Unproven).isRight =>
        ServerAuthentication.Opening.Resumed(held.token)
      case _ =>
        admitted(request, Access.Change.Reads, Access.Session.Absent) match
          case Right(_) =>
            ServerAuthentication.Opening.Issued(ServerAuthentication.Opened(sessions.issue(), secure(request)))
          case Left(_) => ServerAuthentication.Opening.Closed

  def keyed(request: ServerRequest): Either[Problems, ServerAuthentication.Opened] =
    admitted(request, Access.Change.Writes, Access.Session.Absent).flatMap {
      case Access.Admission.Keyed => Right(ServerAuthentication.Opened(sessions.issue(), secure(request)))
      case Access.Admission.Trusted | Access.Admission.Sessioned =>
        Left(NonEmptyVector.one(Access.Problem.KeyRequired))
    }

  private def admitted(
      request: ServerRequest,
      change: Access.Change,
      session: Access.Session
  ): Either[Problems, Access.Admission] =
    ServerAuthentication
      .remote(request)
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
      forwarding = ServerAuthentication.forwarding(request),
      host = request.header(HeaderNames.Host).flatMap(ServerAuthentication.written),
      origin = request.header(HeaderNames.Origin).flatMap(ServerAuthentication.written),
      bearer = request
        .header(HeaderNames.Authorization)
        .filter(_.startsWith("Bearer "))
        .flatMap(header => ServerAuthentication.written(header.stripPrefix("Bearer ").trim)),
      change = change,
      session = session
    )

  private def secure(request: ServerRequest): Boolean =
    request.uri.scheme.exists(_.equalsIgnoreCase("https")) ||
      ServerAuthentication.remote(request).exists(access.proxied(_) == Forwarding.Proxied.ByProxy) &&
      ServerAuthentication.forwardedHttps(request)

object ServerAuthentication:
  enum Opening:
    case Issued(opened: Opened)
    case Resumed(token: SessionToken)
    case Closed

  final case class Opened(issued: SessionKey.Issued, secure: Boolean):
    def setCookie: String =
      val attributes = Vector("Path=/", "HttpOnly", "SameSite=Strict") ++ Option.when(secure)("Secure")
      (s"${SessionKey.cookieName}=${SessionKey.Cookie.text(issued.cookie)}" +: attributes).mkString("; ")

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
