package com.histmersion
package server

import domain.automation.focus.{FocusService, GoalFocus}
import domain.automation.goals.GoalService
import domain.automation.scheduler.SchedulerControllers
import domain.automation.subjects.Goal
import domain.automation.workflows.ObjectiveProgress
import domain.kernel.problem.Problems

final class FocusFacts(goals: GoalService, objectives: Vector[ObjectiveProgress]) extends SchedulerControllers.Goals:
  def facts(state: FocusService.State): Either[Problems, Vector[GoalFocus.Facts]] =
    goals.snapshot.flatMap { snapshot =>
      val open = snapshot.goals.filter(_.goal.status != Goal.Status.Done)
      val rows = state.rows.map(row => row.goal -> row).toMap
      ObjectiveProgress.gathered(objectives, open.map(_.goal.slug).toSet).map { found =>
        open.map { stored =>
          val slug = stored.goal.slug
          val facts = found.getOrElse(slug, ObjectiveProgress.Facts.none)
          val row = rows.getOrElse(slug, FocusService.Row.fresh(slug))
          GoalFocus.Facts(
            goal = slug,
            parent = GoalService.State.parent(snapshot, stored),
            created = GoalFocus.At.lift.rewrapped(stored.createdAt),
            sources = GoalFocus.Count.lift.rewrapped(facts.sources),
            articles = GoalFocus.Count.lift.rewrapped(facts.articles),
            planned = GoalFocus.Count.none,
            unreviewed = GoalFocus.Count.lift.rewrapped(facts.unreviewed),
            compileOpen = GoalFocus.Count.lift.rewrapped(facts.compileOpen),
            pin = row.pin,
            priority = row.priority,
            active = row.active
          )
        }
      }
    }
