package com.histmersion
package domain.automation.goals

import domain.automation.subjects.{Goal, OpenWork, Subject}
import domain.kernel.entity.Id
import kernel.Newtype
import util.data.exchange.{Bundle, Carried, Fingerprint, Span}
import util.identity.{Origin, Record}

import io.github.iltotore.iron.constraint.any.Pure

final case class StoredGoal(
    goal: Goal,
    mark: Carried.Mark,
    createdAt: Bundle.Time,
    notes: Option[StoredGoal.Notes],
    tags: Vector[StoredGoal.Tag],
    regions: Vector[StoredGoal.Region],
    period: Option[Span],
    parentUid: Option[Id[Record]],
    plan: Option[OpenWork.Plan],
    planApprovedAt: Option[Bundle.Time],
    budgetUsd: Option[StoredGoal.Budget],
    links: Vector[StoredGoal.Link],
    schedules: Vector[StoredGoal.Schedule]
)

object StoredGoal:
  enum PlanChoice derives CanEqual:
    case Local, Incoming

  enum PlanOutcome derives CanEqual:
    case Local, Incoming, Different

  def planOutcome(local: StoredGoal, incoming: StoredGoal): PlanOutcome = (local.plan, incoming.plan) match
    case (_, None)                                  => PlanOutcome.Local
    case (None, Some(_))                            => PlanOutcome.Incoming
    case (Some(left), Some(right)) if left == right => PlanOutcome.Local
    case _                                          =>
      (local.planApprovedAt, incoming.planApprovedAt) match
        case (Some(left), Some(right)) if summon[Ordering[Bundle.Time]].gt(right, left) => PlanOutcome.Incoming
        case (Some(left), Some(right)) if summon[Ordering[Bundle.Time]].gt(left, right) => PlanOutcome.Local
        case _                                                                          => PlanOutcome.Different

  def folded(local: StoredGoal, incoming: StoredGoal, from: Origin.Label, choice: PlanChoice): StoredGoal =
    import hearth.kindlings.optics.syntax.*
    val plan = planOutcome(local = local, incoming = incoming) match
      case PlanOutcome.Incoming                                   => incoming
      case PlanOutcome.Different if choice == PlanChoice.Incoming => incoming
      case PlanOutcome.Local | PlanOutcome.Different              => local
    ordered(
      local
        .modify(_.goal.status)
        .using(status => if incoming.goal.status.ordinal > status.ordinal then incoming.goal.status else status)
        .modify(_.notes)
        .setTo(Notes.joined(left = local.notes, right = incoming.notes, from))
        .modify(_.tags)
        .setTo(
          Fingerprint.Text
            .tags(
              left = local.tags.map(Fingerprint.Text.lift.carried(_)),
              right = incoming.tags.map(Fingerprint.Text.lift.carried(_))
            )
            .map(Tag.lift.carried(_))
        )
        .modify(_.regions)
        .setTo(
          Fingerprint.Text
            .names(
              left = local.regions.map(Fingerprint.Text.lift.carried(_)),
              right = incoming.regions.map(Fingerprint.Text.lift.carried(_))
            )
            .map(Region.lift.carried(_))
        )
        .modify(_.period)
        .using(_.orElse(incoming.period))
        .modify(_.parentUid)
        .using(_.orElse(incoming.parentUid))
        .modify(_.plan)
        .setTo(plan.plan)
        .modify(_.planApprovedAt)
        .setTo(plan.planApprovedAt)
        .modify(_.budgetUsd)
        .using(_.orElse(incoming.budgetUsd))
        .modify(_.links)
        .using(links =>
          links ++ incoming.links.filterNot(link =>
            links.exists(held => held.kind == link.kind && held.ref == link.ref)
          )
        )
        .modify(_.schedules)
        .using(schedules =>
          schedules ++ incoming.schedules.filterNot(schedule => schedules.exists(_.kind == schedule.kind))
        )
    )

  type Notes = Notes.T
  object Notes extends Newtype[String, Pure]:
    def joined(left: Option[Notes], right: Option[Notes], from: Origin.Label): Option[Notes] =
      val a = left.map(unwrap(_).trim).filter(_.nonEmpty)
      val b = right.map(unwrap(_).trim).filter(_.nonEmpty)
      (a, b) match
        case (Some(one), Some(two)) if one.contains(two) => Some(carry(one))
        case (Some(one), Some(two)) => Some(carry(s"$one\n\n### From ${unwrap(lift.carried(from))}\n\n$two"))
        case _                      => a.orElse(b).map(carry)
  type Tag = Tag.T
  object Tag extends Newtype[String, Pure]
  type Region = Region.T
  object Region extends Newtype[String, Pure]
  type Budget = Budget.T
  object Budget extends Newtype[BigDecimal, Pure]:
    def capped(asked: Budget): Option[Budget] = Option.when(unwrap(asked) > 0)(asked)
  type Cron = Cron.T
  object Cron extends Newtype[String, Pure]
  type Enabled = Enabled.T
  object Enabled extends Newtype[Boolean, Pure]
  type ScheduleKind = ScheduleKind.T
  object ScheduleKind extends Newtype[String, Pure]

  final case class Link(kind: Goal.Link.Kind, ref: Subject, note: Option[Notes], createdAt: Bundle.Time)
  final case class Schedule(kind: ScheduleKind, cron: Cron, enabled: Enabled, budgetUsd: Option[Budget])
  final case class Alias(alias: Goal.Slug, goalUid: Id[Record], createdAt: Bundle.Time)

  def ordered(value: StoredGoal): StoredGoal =
    import hearth.kindlings.optics.syntax.*
    value
      .modify(_.links)
      .using(
        _.sortBy(link => (Goal.Slug.lift.carried(link.kind.wire), Goal.Slug.lift.carried(link.ref)))(using
          Ordering.Tuple2(using Goal.Slug.listed, Goal.Slug.listed)
        )
      )
      .modify(_.schedules)
      .using(_.sortBy(schedule => Goal.Slug.lift.carried(schedule.kind))(using Goal.Slug.listed))
