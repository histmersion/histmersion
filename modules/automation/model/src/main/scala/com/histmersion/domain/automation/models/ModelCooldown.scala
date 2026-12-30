package com.histmersion
package domain.automation.models

import java.time.temporal.ChronoUnit

final case class ModelCooldown(model: ModelRef, until: Spend.At, since: Spend.At) derives CanEqual:
  def rest(now: Spend.At): ModelCooldown.Rest =
    if Spend.At.after(later = until, earlier = now) then ModelCooldown.Rest.Resting else ModelCooldown.Rest.Ended

  def lift(observed: Option[Spend.At], usable: ModelCooldown.PoolUsable): ModelCooldown.Lift =
    if usable == ModelCooldown.PoolUsable.Usable && observed.exists(seen =>
        Spend.At.after(later = seen, earlier = since)
      )
    then ModelCooldown.Lift.Lifted
    else ModelCooldown.Lift.Kept

object ModelCooldown:
  enum PoolUsable derives CanEqual:
    case Usable, Unusable

  enum Rest derives CanEqual:
    case Resting, Ended

  enum Lift derives CanEqual:
    case Lifted, Kept

  def reported(model: ModelRef, until: Spend.At, now: Spend.At, fallback: Spend.At): ModelCooldown =
    ModelCooldown(
      model = model,
      until = stored(if Spend.At.after(later = until, earlier = now) then until else fallback),
      since = stored(now)
    )

  def newer(kept: ModelCooldown, offered: ModelCooldown): ModelCooldown =
    if Ordering[(Spend.At, Spend.At)].lt((kept.since, kept.until), (offered.since, offered.until)) then offered
    else kept

  def resting(cooldowns: Iterable[ModelCooldown], now: Spend.At): Vector[ModelCooldown] =
    cooldowns.toVector.filter(_.rest(now) == Rest.Resting).sortBy(_.model)

  private def stored(at: Spend.At): Spend.At = Spend.At.of(Spend.At.instant(at).truncatedTo(ChronoUnit.MICROS))
