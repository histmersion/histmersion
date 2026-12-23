package com.histmersion
package domain.library.workflows

import domain.automation.goals.GoalService
import domain.automation.subjects.{Goal, Subject}
import domain.automation.workflows.ObjectiveProgress
import domain.kernel.problem.Problems

import hearth.kindlings.optics.syntax.*

final class SourceObjectives(goals: GoalService) extends ObjectiveProgress:
  def objective: ObjectiveProgress.Objective = ObjectiveProgress.Objective("sources")

  def linked: Either[Problems, Map[Goal.Slug, Vector[Subject]]] =
    goals.snapshot.map(state =>
      state.goals
        .filter(_.links.exists(_.kind == Goal.Link.Kind.Source))
        .map(stored => stored.goal.slug -> stored.links.filter(_.kind == Goal.Link.Kind.Source).map(_.ref).distinct)
        .toMap
    )

  def finished(subjects: Set[Subject]): Either[Problems, Set[Subject]] = Right(subjects)

  def facts(asked: Set[Goal.Slug]): Either[Problems, Map[Goal.Slug, ObjectiveProgress.Facts]] =
    linked.map(found =>
      asked
        .map(goal =>
          goal -> ObjectiveProgress.Facts.none
            .modify(_.sources)
            .setTo(ObjectiveProgress.Count.size(found.getOrElse(goal, Vector.empty)))
        )
        .toMap
    )
