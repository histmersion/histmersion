package com.histmersion
package util.plugins.guard

import domain.kernel.problem.Problems
import plugin.api.{Http, Plugin}
import util.http.{Client, Header, Http as Outbound, HttpProblem, Method, Request, Response, Status, Url}
import util.nonempty.NonEmptyVector
import util.plugins.{Grants, Keyring}

import hearth.kindlings.optics.syntax.*

import scala.annotation.tailrec
import scala.caps.SharedCapability

final class GrantedHttp(
    grants: Grants,
    keyring: Keyring,
    outbound: Outbound,
    largest: Option[Response.Largest] = None,
    diagnostics: GrantedHttp.Diagnostics = GrantedHttp.Diagnostics.General,
    transport: GrantedHttp.Transport = GrantedHttp.Transport.direct
) extends Http:
  def get(url: Http.Url, headers: Vector[Http.Header]): Either[Plugin.Failure, Http.Answer] =
    for
      hidden <- GrantedHttp.signed(headers, keyring)
      answer <- followed(Request(Method.Get, Url.lift.rewrapped(url), GrantedHttp.plain(headers), hidden, None), 0)
      judged <- GrantedHttp.judged(answer).left.map {
        case Plugin.Failure.NotFound if diagnostics == GrantedHttp.Diagnostics.Missing =>
          Plugin.Failure.Unreadable(Plugin.Failure.Reason.lift.carried(answer.diagnostic(Url.lift.rewrapped(url))))
        case failure @ (Plugin.Failure.Unreachable | Plugin.Failure.RateLimited(_, _) | Plugin.Failure.Refused(_) |
            Plugin.Failure.NotFound | Plugin.Failure.Invalid(_) | Plugin.Failure.Broken(_) |
            Plugin.Failure.Unreadable(_)) =>
          failure
      }
    yield judged

  @tailrec private def followed(request: Request, hops: Int): Either[Plugin.Failure, Response] =
    grants.reaches(request.url) match
      case Url.Coverage.Outside => Left(GrantedHttp.ungranted)
      case Url.Coverage.Within  =>
        val network = outbound
        val bound = largest
        val send = new GrantedHttp.Getter:
          def get(timeout: Option[Client.Seconds]): Either[Problems, Response] =
            val asked = request.modify(_.timeout).setTo(timeout.orElse(request.timeout))
            bound match
              case None        => network.send(asked)
              case Some(limit) =>
                val malformed = NonEmptyVector.one(HttpProblem.Malformed(asked.url))
                asked.url.host.toRight(malformed).flatMap(network.addresses).flatMap {
                  case first +: _ => network.download(asked, first, limit)
                  case _          => Left(malformed)
                }
        val response = transport.get(send).left.map(_ => Plugin.Failure.Unreachable)
        response match
          case Left(_)       => Left(Plugin.Failure.Unreachable)
          case Right(answer) =>
            answer.redirect(request.url) match
              case None                                    => Right(answer)
              case Some(_) if hops >= GrantedHttp.hopLimit => Left(Plugin.Failure.Unreachable)
              case Some(next)                              => followed(GrantedHttp.hop(request, next), hops + 1)

object GrantedHttp:
  trait Getter extends SharedCapability:
    def get(timeout: Option[Client.Seconds]): Either[Problems, Response]

  trait Transport extends SharedCapability:
    def get(called: Getter^): Either[Problems, Response]

  object Transport:
    def direct: Transport = new Transport:
      def get(called: Getter^): Either[Problems, Response] = called.get(None)

  enum Diagnostics derives CanEqual:
    case General, Missing

  private def ungranted: Plugin.Failure = Plugin.Failure.Broken(Plugin.Failure.Breakage.Ungranted)

  private[guard] def hopLimit: Int = 5

  private def hop(request: Request, next: Url): Request =
    val sameHost = next.host.isDefined && next.host == request.url.host
    Request(Method.Get, next, request.headers, if sameHost then request.hidden else Vector.empty, None)

  private[guard] def plain(headers: Vector[Http.Header]): Vector[Header] =
    headers.collect { case Http.Header(name, Http.Header.Value.Plain(text)) =>
      Header(Header.Name.lift.rewrapped(name), Header.Value.lift.rewrapped(text))
    }

  private[guard] def signed(
      headers: Vector[Http.Header],
      keyring: Keyring
  ): Either[Plugin.Failure, Vector[Header.Hidden]] =
    val looked = headers.collect {
      case Http.Header(name, Http.Header.Value.Hidden(credential)) =>
        keyring
          .credential(credential.setting)
          .map(secret => Header.Hidden(Header.Name.lift.rewrapped(name), secret.map(Header.Value.lift.rewrapped(_))))
          .toRight(Plugin.Failure.Invalid(Plugin.Failure.Field.lift.rewrapped(credential.setting)))
      case Http.Header(name, Http.Header.Value.Bearer(credential)) =>
        keyring
          .credential(credential.setting)
          .map(secret =>
            Header.Hidden(
              Header.Name.lift.rewrapped(name),
              secret.map(text => Header.Value.bearer(Header.Value.lift.rewrapped(text)))
            )
          )
          .toRight(Plugin.Failure.Invalid(Plugin.Failure.Field.lift.rewrapped(credential.setting)))
    }
    looked.collectFirst { case Left(failure) => failure }.toLeft(looked.collect { case Right(hidden) => hidden })

  private[guard] def judged(answer: Response): Either[Plugin.Failure, Http.Answer] =
    answer.status.family match
      case Status.Family.Success =>
        Right(
          Http.Answer(
            Http.Answer.Status.lift.rewrapped(answer.status),
            answer.headers
              .map(header =>
                Http.Header.Name.lift.rewrapped(header.name.lowered) -> Http.Header.Value.Text.lift
                  .rewrapped(header.value)
              )
              .distinctBy(_._1)
              .toMap,
            Http.Answer.Body.of(answer.body.toBytes)
          )
        )
      case Status.Family.Informational | Status.Family.Redirection | Status.Family.ClientError |
          Status.Family.ServerError =>
        Left(failure(answer))

  private[guard] def failure(answer: Response): Plugin.Failure =
    if answer.status == Status(404) || answer.status == Status(410) then Plugin.Failure.NotFound
    else if answer.status == Status(429) || answer.status == Status(503) then
      Plugin.Failure.RateLimited(
        answer.retryAfter.map(Plugin.Failure.Seconds.lift.rewrapped(_)),
        answer.headers
          .filter(header => GrantedHttp.rateHeaders.exists(_.sameAs(header.name) == Header.Match.Same))
          .map(header =>
            Http.Header.Name.lift.rewrapped(header.name.lowered) -> Http.Header.Value.Text.lift.rewrapped(header.value)
          )
          .distinctBy(_._1)
          .toMap
      )
    else if answer.status == Status(401) || answer.status == Status(402) || answer.status == Status(403) then
      Plugin.Failure.Refused(Plugin.Failure.Reason("the upstream refused the request"))
    else Plugin.Failure.Unreachable

  private def rateHeaders: Vector[Header.Name] = Vector(
    Header.Name("retry-after"),
    Header.Name("x-ratelimit-limit"),
    Header.Name("x-ratelimit-remaining"),
    Header.Name("x-ratelimit-retry-after")
  )
