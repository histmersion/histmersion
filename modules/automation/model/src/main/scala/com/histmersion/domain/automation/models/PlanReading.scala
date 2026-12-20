package com.histmersion
package domain.automation.models

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

final case class PlanReading(
    window: PlanReading.Window,
    used: PlanReading.Percent,
    resetsAt: Option[Spend.At],
    rejected: PlanReading.Rejected,
    observedAt: Spend.At,
    source: PlanReading.Source
) derives CanEqual:
  def left: BigDecimal = (BigDecimal(100) - PlanReading.Percent.value(used)).max(0)

object PlanReading:
  type Limit = Limit.T
  object Limit extends Newtype[String, Pure]:
    private[models] def text(limit: Limit): String = unwrap(limit)

  type Kind = Kind.T
  object Kind extends Newtype[String, Pure]:
    private[models] def text(kind: Kind): String = unwrap(kind)

  type Percent = Percent.T
  object Percent extends Newtype[BigDecimal, Pure]:
    private[models] def value(percent: Percent): BigDecimal = unwrap(percent)
    def of(value: BigDecimal): Percent = carry(value)

  final case class Window(limit: Limit, kind: Kind, model: Option[ModelRef.Model]) derives CanEqual

  object Window:
    given Ordering[Window] =
      Ordering.by(window =>
        (Limit.text(window.limit), Kind.text(window.kind), window.model.fold("")(ModelRef.Wire.text(_)))
      )

  enum Rejected derives CanEqual:
    case Rejected, Accepted

  enum Source derives CanEqual:
    case Run, Mod, Interactive, AppServer, Limit, Probe

  given Ordering[PlanReading] =
    Ordering.by((reading: PlanReading) =>
      (
        reading.observedAt,
        Percent.value(reading.used),
        reading.rejected == Rejected.Rejected,
        reading.resetsAt,
        reading.source.ordinal
      )
    )

  def newest(readings: Vector[PlanReading]): Vector[PlanReading] =
    readings.groupBy(_.window).values.map(_.max).toVector.sortBy(_.window)

  def current(readings: Vector[PlanReading], now: Spend.At, model: Option[ModelRef.Model]): Vector[PlanReading] =
    newest(readings)
      .filter(_.resetsAt.forall(reset => Spend.At.after(later = reset, earlier = now)))
      .filter(reading => reading.window.model.isEmpty || model.isEmpty || reading.window.model == model)
