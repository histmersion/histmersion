package com.histmersion.util.basemap

import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.kernel.Newtype
import com.histmersion.util.http.{Header, HttpProblem, Response, Status}
import io.github.iltotore.iron.constraint.any.Pure
import java.time.{Duration, Instant, ZonedDateTime}
import java.time.format.DateTimeFormatter
import scala.util.Try

object BasemapRetry:
  type Retries = Retries.T
  object Retries extends Newtype[Int, Pure]:
    private[basemap] def rawOf(retries: Retries): Int = unwrap(retries)

  type Attempt = Attempt.T
  object Attempt extends Newtype[Int, Pure]:
    def next(attempt: Attempt): Attempt = carry(unwrap(attempt) + 1)
    private[basemap] def permits(attempt: Attempt, retries: Retries): Boolean = unwrap(attempt) < Retries.rawOf(retries)
    private[basemap] def backoff(attempt: Attempt): Duration = Duration.ofSeconds(1L << unwrap(attempt).max(0).min(10))

  private def requested(response: Response, now: Instant): Option[Duration] =
    response
      .header(Header.Name("Retry-After"))
      .map(value => Basemap.Text.rawOf(Basemap.Text.lift.carried(value)).trim)
      .filter(_.nonEmpty)
      .flatMap { raw =>
        raw.toLongOption
          .map(Duration.ofSeconds)
          .orElse(
            Try(ZonedDateTime.parse(raw, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant).toOption
              .map(at => Duration.between(now, at))
          )
      }
      .map(wait => if wait.isNegative then Duration.ZERO else wait)

  def response(
      answer: Response,
      attempt: Attempt,
      retries: Retries,
      now: Instant
  ): Option[Duration] =
    val throttled = Set(Status(429), Status(502), Status(503), Status(504)).contains(answer.status)
    if !throttled || !Attempt.permits(attempt, retries) then None
    else
      val wait = requested(answer, now).getOrElse(Attempt.backoff(attempt))
      Option.when(wait.compareTo(Duration.ofSeconds(300L)) <= 0)(wait)

  def network(problems: Problems, attempt: Attempt, retries: Retries): Option[Duration] =
    val disconnected = problems.toVector.forall {
      case HttpProblem.Unreachable(_, _) | HttpProblem.TimedOut(_, _) | HttpProblem.Unresolved(_, _) => true
      case _                                                                                         => false
    }
    Option.when(disconnected && Attempt.permits(attempt, retries))(Attempt.backoff(attempt))
