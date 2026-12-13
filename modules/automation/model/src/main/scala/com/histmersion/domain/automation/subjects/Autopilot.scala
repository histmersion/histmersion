package com.histmersion
package domain.automation.subjects

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import java.time.{Instant, ZoneOffset}

import scala.math.ceil

object Autopilot:
  type Enabled = Enabled.T
  object Enabled extends Newtype[Boolean, Pure]

  type Draining = Draining.T
  object Draining extends Newtype[Boolean, Pure]

  type Count = Count.T
  object Count extends Newtype[Int, Pure]:
    def of[A](values: Vector[A]): Count = carry(values.size)
    def cap(base: Count, backlog: Count, share: Share, ceiling: Count): Count =
      if unwrap(base) <= 0 then carry(0)
      else if Share.scaled(share) <= 0.0 then base
      else
        carry(
          unwrap(base)
            .max(
              ceil(unwrap(backlog).max(0).toDouble * Share.scaled(share))
                .min(Int.MaxValue.toDouble)
                .toInt
            )
            .min(unwrap(ceiling).max(0))
        )

  type Share = Share.T
  object Share extends Newtype[Double, Pure]:
    private[Autopilot] def scaled(share: Share): Double = unwrap(share)

  type Time = Time.T
  object Time extends Newtype[Instant, Pure]:
    def dayStart(now: Time): Time = carry(
      unwrap(now).atZone(ZoneOffset.UTC).toLocalDate.atStartOfDay(ZoneOffset.UTC).toInstant
    )
    private[Autopilot] def since(at: Time, start: Time): Boolean = !unwrap(at).isBefore(unwrap(start))

  final case class Switch(enabled: Enabled, draining: Draining)
  object Switch:
    def off: Switch = Switch(Enabled(literal = false), Draining(literal = false))

  final case class Facts(switch: Switch, backlog: Count, ingested: Count)

  def facts(switch: Switch, items: Vector[Item], ingested: Vector[Time], now: Time): Facts =
    Facts(
      switch,
      backlog =
        Count.of(items.filter(item => item.kind == Item.Kind("oa-ingest") && item.status == Item.Status.Pending)),
      ingested = Count.of(ingested.filter(at => Time.since(at = at, start = Time.dayStart(now))))
    )
