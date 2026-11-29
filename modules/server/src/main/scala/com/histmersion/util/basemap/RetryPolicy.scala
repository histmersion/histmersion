package com.histmersion
package util.basemap

import java.time.Instant
import io.github.iltotore.iron.constraint.any.Pure

trait RetryPolicy:
  def backoffMs(attempt: Int): RetryWait.Ms

  def slowDown(
      code: RangeHttp.StatusCode,
      retryAfter: Option[RetryPolicy.RetryAfterHeader],
      attempt: Int,
      maxRetries: RetryPolicy.MaxRetries,
      maxRetryAfterSeconds: RetryPolicy.RetryAfterCap,
      now: Instant
  ): Option[RetryWait]

object RetryPolicy:
  type MaxRetries = MaxRetries.T
  object MaxRetries extends Newtype[Int, Pure]
  type RetryAfterCap = RetryAfterCap.T
  object RetryAfterCap extends Newtype[Int, Pure]
  type RetryAfterHeader = RetryAfterHeader.T
  object RetryAfterHeader extends Newtype[String, Pure]
