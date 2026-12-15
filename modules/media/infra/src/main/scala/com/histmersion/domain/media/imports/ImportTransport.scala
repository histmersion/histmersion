package com.histmersion
package domain.media.imports

import domain.kernel.problem.Problems
import util.http.Response
import util.plugins.guard.GrantedHttp
import util.runtime.Live

import java.time.{Clock, Duration}

import scala.annotation.tailrec
import scala.caps.SharedCapability

final class ImportTransport(
    policy: Live[MediaRequests],
    pacing: ImportTransport.Pacing,
    clock: Clock,
    waiting: MediaHttp.Wait
) extends GrantedHttp.Transport:
  def get(called: GrantedHttp.Getter^): Either[Problems, Response] =
    val settings = policy.current
    fetch(called, MediaRequests.Attempt(0), settings)

  @tailrec private def fetch(
      called: GrantedHttp.Getter^,
      attempt: MediaRequests.Attempt,
      settings: MediaRequests
  ): Either[Problems, Response] =
    pacing.enter(settings)
    called.get(Some(settings.timeout)) match
      case Left(problems)  => Left(problems)
      case Right(response) =>
        MediaHttp.retry(response, attempt, settings, clock.instant()) match
          case None        => Right(response)
          case Some(delay) =>
            waiting.pause(delay)
            fetch(called, MediaRequests.Attempt.next(attempt), settings)

object ImportTransport:
  trait Pacing extends SharedCapability:
    def enter(settings: MediaRequests): Unit

  def gap(settings: MediaRequests, declared: Duration): Duration =
    val minimum = MediaRequests.Interval.period(settings.interval)
    if minimum.compareTo(declared) >= 0 then minimum else declared
