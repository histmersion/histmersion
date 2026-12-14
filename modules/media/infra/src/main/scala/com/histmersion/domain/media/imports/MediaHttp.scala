package com.histmersion
package domain.media.imports

import domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import kernel.Newtype
import util.http.{Header, Http, HttpProblem, Method, Request, Response, Status, Url}
import util.nonempty.NonEmptyVector
import util.runtime.{Live, RateGate, Scope}

import io.github.iltotore.iron.constraint.any.Pure

import java.time.{Clock, Duration, Instant, ZonedDateTime}
import java.time.format.DateTimeFormatter
import java.util.concurrent.ConcurrentHashMap

import scala.annotation.tailrec
import scala.caps.SharedCapability
import scala.util.Try

final class MediaHttp(http: Http^, policy: Live[MediaRequests], clock: Clock, waiting: MediaHttp.Wait)
    extends SharedCapability:
  final private class Pace(val interval: MediaRequests.Interval, val gate: RateGate)
  private val gates = ConcurrentHashMap[Url.Host, Pace]()

  def get(url: Url, largest: Response.Largest): Either[Problems, Response] =
    followed(url, largest, MediaRequests.Redirects(0), policy.current)

  @tailrec private def followed(
      url: Url,
      largest: Response.Largest,
      hops: MediaRequests.Redirects,
      settings: MediaRequests
  ): Either[Problems, Response] =
    fetch(url, largest, MediaRequests.Attempt(0), settings) match
      case Left(problems) => Left(problems)
      case Right(answer)  =>
        answer.redirect(url) match
          case None                                                                                     => Right(answer)
          case Some(next) if MediaRequests.Redirects.permits(hops = hops, maximum = settings.redirects) =>
            followed(next, largest, MediaRequests.Redirects.next(hops), settings)
          case Some(_) => Left(NonEmptyVector.one(MediaHttp.Problem.Redirected(url)))

  @tailrec private def fetch(
      url: Url,
      largest: Response.Largest,
      attempt: MediaRequests.Attempt,
      settings: MediaRequests
  ): Either[Problems, Response] =
    val answer = for
      host <- url.host.toRight(NonEmptyVector.one(HttpProblem.Malformed(url)))
      addresses <- http.addresses(host)
      address <- addresses.headOption.toRight(NonEmptyVector.one(HttpProblem.Malformed(url)))
      _ = gates
        .compute(
          host,
          (_, previous) =>
            Option(previous)
              .filter(_.interval == settings.interval)
              .getOrElse(
                Pace(settings.interval, RateGate(clock, MediaRequests.Interval.period(settings.interval)))
              )
        )
        .gate
        .enter()
      answer <- http.download(
        Request(Method.Get, url, Vector.empty, Vector.empty, None, Some(settings.timeout)),
        address,
        largest
      )
    yield answer
    answer match
      case Right(response) =>
        MediaHttp.retry(response, attempt, settings, clock.instant()) match
          case None         => Right(response)
          case Some(period) =>
            waiting.pause(period)
            fetch(url, largest, MediaRequests.Attempt.next(attempt), settings)
      case Left(problems) => Left(problems)

object MediaHttp:
  def apply(http: Http^, settings: MediaRequests, clock: Clock, waiting: Wait): MediaHttp^ =
    new MediaHttp(http, Live.fixed(settings), clock, waiting)

  trait Wait:
    def pause(period: Duration): Unit

  def waiting: Wait = new Wait:
    def pause(period: Duration): Unit = Scope.sleep(period)

  enum Problem extends KernelProblem derives CanEqual:
    case Redirected(url: Url)
    case Answered(url: Url, status: Status)
    def outcome: Outcome = Outcome.Unavailable

  private object Text extends Newtype[String, Pure]:
    def retryAfter(header: Header.Value, now: Instant): Option[Duration] =
      val text = unwrap(Text.lift.carried(header))
      text.trim.toLongOption
        .flatMap(seconds => Try(Duration.ofSeconds(seconds)).toOption)
        .orElse(
          Try(ZonedDateTime.parse(text.trim, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant).toOption
            .map(at => Duration.between(now, at))
        )
        .map(wait => if wait.isNegative then Duration.ZERO else wait)

  def retry(
      response: Response,
      attempt: MediaRequests.Attempt,
      settings: MediaRequests,
      now: Instant
  ): Option[Duration] =
    val throttled = Set(Status(429), Status(502), Status(503), Status(504)).contains(response.status)
    if !throttled || !MediaRequests.Attempt.permits(attempt = attempt, maximum = settings.retries) then None
    else
      val wait = response
        .header(Header.Name("Retry-After"))
        .flatMap(Text.retryAfter(_, now))
        .getOrElse(MediaRequests.Attempt.backoff(attempt))
      Option.when(MediaRequests.Seconds.admits(settings.maxRetryAfter, wait))(wait)
