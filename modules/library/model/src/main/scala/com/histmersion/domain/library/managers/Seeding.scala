package com.histmersion
package domain.library.managers

import domain.automation.autopilot.AutopilotPolicy
import domain.automation.focus.{FocusService, GoalFocus}
import domain.automation.goals.{GoalService, StoredGoal}
import domain.automation.managers.Manager
import domain.automation.subjects.Goal
import kernel.Newtype
import util.data.exchange.Bundle

import io.github.iltotore.iron.constraint.numeric.{Greater, Positive}

object Seeding:
  type Count = Count.T
  object Count extends Newtype[Int, Greater[-1]]:
    def first[A](values: Vector[A], count: Count): Vector[A] = values.take(unwrap(count))
    private[managers] def off(count: Count): Boolean = unwrap(count) == 0
    private[managers] def reached[A](values: Vector[A], count: Count): Boolean = values.size >= unwrap(count)

  type Hours = Hours.T
  object Hours extends Newtype[Int, Positive]:
    def period(hours: Hours): AutopilotPolicy.Hours = AutopilotPolicy.Hours.lift.carried(hours)

  final case class Settings(goalsPerTick: Count, everyHours: Hours, ingestPerGoal: Count) derives CanEqual

  final case class Sourceless(
      goal: Goal.Slug,
      watcher: Manager.Id,
      standing: GoalFocus.Level,
      created: Bundle.Time
  ) derives CanEqual

  private def finished(status: Goal.Status): Boolean = status == Goal.Status.Reviewed || status == Goal.Status.Done

  def sourceless(state: GoalService.State, focus: FocusService.State, watchers: Vector[Manager]): Vector[Sourceless] =
    val rows = focus.rows.map(row => row.goal -> row).toMap
    val watching = watchers
      .filter(watcher => watcher.kind == WatchKind.kind && watcher.state == Manager.State.Active)
      .flatMap(watcher => watcher.goal.map(_ -> watcher.id))
      .sortBy((_, id) => id)(using Manager.Id.collated)
      .distinctBy((goal, _) => goal)
      .toMap
    state.goals
      .filterNot(stored => finished(stored.goal.status))
      .filterNot(linksSources)
      .flatMap(stored =>
        watching.get(stored.goal.slug).map { watcher =>
          val row = rows.getOrElse(stored.goal.slug, FocusService.Row.fresh(stored.goal.slug))
          Sourceless(
            stored.goal.slug,
            watcher,
            GoalFocus.Level.standing(row.priority, row.pin),
            stored.createdAt
          )
        }
      )
      .sortBy(found => (found.standing, found.created, found.goal))(using
        Ordering.Tuple3(using Ordering[GoalFocus.Level].reverse, Ordering[Bundle.Time], Ordering[Goal.Slug])
      )

  def due(
      goals: Vector[(Sourceless, Option[AutopilotPolicy.At])],
      settings: Settings,
      now: AutopilotPolicy.At
  ): Vector[Sourceless] =
    if Count.off(settings.goalsPerTick) then Vector.empty
    else
      Count.first(
        goals
          .filter((_, last) =>
            AutopilotPolicy.due(last, Hours.period(settings.everyHours), now) == AutopilotPolicy.Due.Now
          )
          .map((found, _) => found),
        settings.goalsPerTick
      )

  private def linksSources(stored: StoredGoal): Boolean = stored.links.exists(_.kind == Goal.Link.Kind.Source)
