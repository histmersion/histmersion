package com.histmersion
package domain.automation.models

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

final case class PlanStanding(verdict: PlanStanding.Verdict, windows: Vector[PlanStanding.WindowState])
    derives CanEqual:
  def use: PlanStanding.Use = verdict match
    case PlanStanding.Verdict.Usable(_)     => PlanStanding.Use.Usable
    case PlanStanding.Verdict.Blocked(_, _) => PlanStanding.Use.Blocked

object PlanStanding:
  type Seconds = Seconds.T
  object Seconds extends Newtype[Long, Pure]:
    private[models] def count(seconds: Seconds): Long = unwrap(seconds)

  final case class Rules(floors: PlanFloors, default: PlanFloors.Floor, stale: Seconds, margin: PlanFloors.Floor)
      derives CanEqual

  enum Use derives CanEqual:
    case Usable, Blocked

  enum Held derives CanEqual:
    case Held, Free

  type Reason = Reason.T
  object Reason extends Newtype[String, Pure]

  type PlanType = PlanType.T
  object PlanType extends Newtype[String, Pure]

  final case class Refusal(reason: Reason, until: Option[Spend.At]) derives CanEqual:
    private[models] def active(now: Spend.At): Boolean =
      until.forall(end => Spend.At.after(later = end, earlier = now))

  final case class State(
      held: Held,
      floors: Option[PlanFloors.Spec],
      refusal: Option[Refusal],
      planType: Option[PlanType]
  ) derives CanEqual

  object State:
    def none: State = State(held = Held.Free, floors = None, refusal = None, planType = None)

  enum Staleness derives CanEqual:
    case Fresh, Stale

  enum Blocking derives CanEqual:
    case Rejected(kind: PlanReading.Kind)
    case Below(kind: PlanReading.Kind, left: BigDecimal, floor: PlanFloors.Floor)
    case StaleBelow(kind: PlanReading.Kind, left: BigDecimal, floor: PlanFloors.Floor, margin: PlanFloors.Floor)

  final case class WindowState(
      reading: PlanReading,
      floor: PlanFloors.Floor,
      staleness: Staleness,
      blocking: Option[Blocking]
  ) derives CanEqual

  enum Note derives CanEqual:
    case NoReading, Stale

  enum Why derives CanEqual:
    case Held
    case Refused(reason: Reason)
    case Window(blocking: Blocking)

  enum Verdict derives CanEqual:
    case Usable(note: Option[Note])
    case Blocked(why: Vector[Why], until: Option[Spend.At])

  enum Need derives CanEqual:
    case NoReading, StaleOnly

  def window(reading: PlanReading, rules: Rules, now: Spend.At): WindowState =
    val floor = rules.floors.of(reading.window, rules.default)
    val percent = BigDecimal(PlanFloors.Floor.percent(floor))
    val margin = BigDecimal(PlanFloors.Floor.percent(rules.margin))
    val stale =
      Spend.At.after(later = now, earlier = Spend.At.later(reading.observedAt, Seconds.count(rules.stale)))
    val left = reading.left
    val kind = reading.window.kind
    val blocking =
      if reading.rejected == PlanReading.Rejected.Rejected then Some(Blocking.Rejected(kind))
      else if !stale && left <= percent then Some(Blocking.Below(kind, left, floor))
      else if stale && left < percent + margin then
        Some(Blocking.StaleBelow(kind, left, floor = floor, margin = rules.margin))
      else None
    WindowState(reading, floor, if stale then Staleness.Stale else Staleness.Fresh, blocking)

  def of(
      readings: Vector[PlanReading],
      state: State,
      rules: Rules,
      now: Spend.At,
      model: Option[ModelRef.Model]
  ): PlanStanding =
    val windows = PlanReading.current(readings, now, model).map(window(_, rules, now))
    val blocking = windows.filter(_.blocking.isDefined)
    val verdict =
      if state.held == Held.Held then Verdict.Blocked(Vector(Why.Held), None)
      else
        state.refusal.filter(_.active(now)) match
          case Some(refusal)             => Verdict.Blocked(Vector(Why.Refused(refusal.reason)), refusal.until)
          case None if blocking.nonEmpty =>
            Verdict.Blocked(
              blocking.flatMap(_.blocking).map(Why.Window(_)),
              blocking.flatMap(_.reading.resetsAt).minByOption(Spend.At.instant)
            )
          case None if windows.isEmpty                                => Verdict.Usable(Some(Note.NoReading))
          case None if windows.exists(_.staleness == Staleness.Stale) => Verdict.Usable(Some(Note.Stale))
          case None                                                   => Verdict.Usable(None)
    PlanStanding(verdict, windows)

  def need(
      readings: Vector[PlanReading],
      state: State,
      rules: Rules,
      now: Spend.At,
      model: Option[ModelRef.Model]
  ): Option[Need] =
    if state.held == Held.Held || state.refusal.exists(_.active(now)) then None
    else
      val windows = PlanReading.current(readings, now, model).map(window(_, rules, now))
      val blocking = windows.filter(_.blocking.isDefined)
      if windows.isEmpty then Some(Need.NoReading)
      else
        Option.when(
          blocking.nonEmpty && blocking.forall(state =>
            state.staleness == Staleness.Stale &&
              state.reading.rejected == PlanReading.Rejected.Accepted &&
              state.reading.left > BigDecimal(PlanFloors.Floor.percent(state.floor))
          )
        )(Need.StaleOnly)
