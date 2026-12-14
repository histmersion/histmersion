package com.histmersion
package domain.media.imports

import kernel.Newtype
import util.http.Client

import io.github.iltotore.iron.constraint.any.Pure

import java.time.Duration

final case class MediaRequests(
    interval: MediaRequests.Interval,
    timeout: Client.Seconds,
    retries: MediaRequests.Attempt,
    maxRetryAfter: MediaRequests.Seconds,
    redirects: MediaRequests.Redirects
)

object MediaRequests:
  type Interval = Interval.T
  object Interval extends Newtype[Long, Pure]:
    private[imports] def period(interval: Interval): Duration = Duration.ofMillis(unwrap(interval).max(0L))

  type Attempt = Attempt.T
  object Attempt extends Newtype[Int, Pure]:
    private[imports] def next(attempt: Attempt): Attempt = carry(unwrap(attempt) + 1)
    private[imports] def permits(attempt: Attempt, maximum: Attempt): Boolean = unwrap(attempt) < unwrap(maximum)
    private[imports] def backoff(attempt: Attempt): Duration = Duration.ofSeconds(1L << unwrap(attempt).max(0).min(10))

  type Seconds = Seconds.T
  object Seconds extends Newtype[Long, Pure]:
    private[imports] def admits(maximum: Seconds, wait: Duration): Boolean =
      wait.compareTo(Duration.ofSeconds(unwrap(maximum))) <= 0

  type Redirects = Redirects.T
  object Redirects extends Newtype[Int, Pure]:
    private[imports] def permits(hops: Redirects, maximum: Redirects): Boolean = unwrap(hops) < unwrap(maximum)
    private[imports] def next(hops: Redirects): Redirects = carry(unwrap(hops) + 1)
