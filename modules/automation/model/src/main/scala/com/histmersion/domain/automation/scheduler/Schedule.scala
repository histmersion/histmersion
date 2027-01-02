package com.histmersion
package domain.automation.scheduler

import domain.automation.managers.{Cron, Manager}
import domain.automation.subjects.Goal

final case class Schedule(
    at: Manager.Time,
    mode: SchedulerService.Mode,
    lastPass: Option[Manager.Time],
    goals: Vector[Schedule.Row]
) derives CanEqual

object Schedule:
  enum Next derives CanEqual:
    case Due
    case At(time: Manager.Time)
    case Never
    case Off(state: Manager.State)

  final case class Firing(manager: Manager.Id, cron: Cron.Text, next: Next) derives CanEqual

  final case class Wait(
      item: Manager.Item.Id,
      manager: Manager.Id,
      target: Manager.Item.Target,
      why: Pass.Why,
      position: SchedulerService.Position
  ) derives CanEqual

  final case class Row(
      goal: Option[Goal.Slug],
      firings: Vector[Firing],
      started: Vector[Manager.Item.Id],
      waiting: Vector[Wait],
      notDueUntil: Option[Manager.Time]
  ) derives CanEqual:
    def next: Option[Manager.Time] = firings
      .flatMap(_.next match
        case Next.At(time)                       => Vector(time)
        case Next.Due | Next.Never | Next.Off(_) => Vector.empty)
      .minOption
    def holds: Vector[Pass.Why] = waiting.map(_.why).distinct

  def firing(manager: Manager, now: Manager.Time): Option[Firing] =
    manager.cron.map(text => Firing(manager.id, text, next(manager, text, now)))

  private def next(manager: Manager, text: Cron.Text, now: Manager.Time): Next =
    manager.state match
      case Manager.State.Paused | Manager.State.Stopped => Next.Off(manager.state)
      case Manager.State.Active                         =>
        manager.nextTick match
          case Some(due) if Manager.Time.due(time = Manager.Time.of(due), now = now) => Next.Due
          case Some(due)                                                             => Next.At(Manager.Time.of(due))
          case None                                                                  =>
            Cron
              .parse(text)
              .toOption
              .flatMap(_.next(Manager.Time.firing(now)))
              .fold(Next.Never)(found => Next.At(Manager.Time.of(found)))

  def of(
      managers: Vector[Manager],
      items: Vector[Manager.Item],
      decision: SchedulerService.Decision,
      now: Manager.Time,
      lastPass: Option[Manager.Time]
  ): Schedule =
    val goalOf = managers.map(manager => manager.id -> manager.goal).toMap
    val ownedBy = (id: Manager.Id) => goalOf.getOrElse(id, None)
    val goals = managers.map(_.goal).distinct
    val rows = goals.map { goal =>
      val own = managers.filter(_.goal == goal).sortBy(_.id)(using Manager.Id.collated)
      val ownIds = own.map(_.id).toSet
      Row(
        goal = goal,
        firings = own.flatMap(firing(_, now)),
        started =
          decision.started.filter(found => ownedBy(found.candidate.manager.id) == goal).map(_.candidate.item.id),
        waiting = decision.waiting
          .filter(found => ownedBy(found.candidate.manager.id) == goal)
          .map(found =>
            Wait(
              found.candidate.item.id,
              found.candidate.manager.id,
              found.candidate.item.target,
              found.why,
              found.position
            )
          ),
        notDueUntil = items
          .filter(item =>
            ownIds.contains(item.manager) && item.status == Manager.Item.Status.Pending &&
              item.notBefore.exists(at => !Manager.Time.due(time = at, now = now))
          )
          .flatMap(_.notBefore)
          .minOption
      )
    }
    Schedule(
      at = now,
      mode = decision.mode,
      lastPass = lastPass,
      goals = rows
        .filter(row =>
          row.firings.nonEmpty || row.started.nonEmpty || row.waiting.nonEmpty || row.notDueUntil.isDefined
        )
        .sorted(using ordered(now))
    )

  private def ordered(now: Manager.Time): Ordering[Row] =
    val due = (row: Row) => row.firings.exists(_.next == Next.Due)
    val upcoming = (row: Row) => if due(row) then Some(now) else row.next
    Ordering
      .by[Row, (Boolean, Option[Manager.Time])](row => (upcoming(row).isEmpty, upcoming(row)))
      .orElseBy(row => (row.goal.isEmpty, row.goal))
