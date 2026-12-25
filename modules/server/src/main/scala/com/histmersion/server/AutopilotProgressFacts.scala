package com.histmersion
package server

import domain.automation.autopilot.{AutopilotPolicy, AutopilotProgress}
import domain.automation.goals.GoalService
import domain.automation.subjects.{Goal, Subject}
import domain.automation.workflows.ObjectiveProgress
import domain.kernel.problem.Problems

final class AutopilotProgressFacts(goals: GoalService, objectives: Vector[ObjectiveProgress])
    extends AutopilotProgress.Goals:
  def facts: Either[Problems, Vector[AutopilotProgress.Facts]] =
    for
      snapshot <- goals.snapshot
      slugs = snapshot.goals.map(_.goal.slug).toSet
      found <- ObjectiveProgress.gathered(objectives, slugs)
      linked <- objectives.foldLeft[Either[Problems, Map[Goal.Slug, Vector[Subject]]]](Right(Map.empty)) {
        (before, objective) =>
          before.flatMap(kept =>
            objective.linked.map(more =>
              more.foldLeft(kept)((joined, entry) =>
                joined.updated(entry._1, joined.getOrElse(entry._1, Vector.empty) ++ entry._2)
              )
            )
          )
      }
    yield snapshot.goals.map { stored =>
      val slug = stored.goal.slug
      AutopilotProgress.Facts(
        slug = slug,
        title = stored.goal.title,
        stage = stored.goal.status,
        parent = GoalService.State.parent(snapshot, stored),
        sources = AutopilotPolicy.Count.lift.rewrapped(found.getOrElse(slug, ObjectiveProgress.Facts.none).sources),
        articles = linked.getOrElse(slug, Vector.empty)
      )
    }
