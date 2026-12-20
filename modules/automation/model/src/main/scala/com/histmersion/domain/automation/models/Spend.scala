package com.histmersion
package domain.automation.models

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import java.time.{Clock, Instant}

final case class Spend(at: Spend.At, tokens: Usage.Tokens, usd: Price.Usd) derives CanEqual:
  def amount(measure: Measure): BigDecimal = measure match
    case Measure.Tokens => BigDecimal(tokens.count)
    case Measure.Usd    => Price.Usd.amount(usd)

object Spend:
  type At = At.T
  object At extends Newtype[Instant, Pure]:
    def now(clock: Clock): At = carry(clock.instant())
    private[models] def of(instant: Instant): At = carry(instant)
    private[models] def instant(at: At): Instant = unwrap(at)
    private[models] given Ordering[At] = Ordering.fromLessThan((one, other) => unwrap(one).isBefore(unwrap(other)))
    private[models] def later(at: At, seconds: Long): At = carry(unwrap(at).plusSeconds(seconds))
    private[models] def before(earlier: At, later: At): Boolean = unwrap(earlier).isBefore(unwrap(later))
    private[models] def after(later: At, earlier: At): Boolean = unwrap(later).isAfter(unwrap(earlier))
