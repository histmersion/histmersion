package com.histmersion
package domain.library.search

import domain.automation.goals.GoalService
import domain.automation.subjects.Goal
import domain.kernel.problem.Problems
import domain.library.Citekey

final class GoalLinks(goals: GoalService) extends Search.Goals:
  def linked(goal: Filter.Goal): Either[Problems, Vector[Citekey]] =
    goals.snapshot.map(state => GoalLinks.sourcesOf(state, Goal.Slug.lift.carried(goal)))

object GoalLinks:
  def sourcesOf(state: GoalService.State, slug: Goal.Slug): Vector[Citekey] =
    GoalService.State
      .located(state, slug)
      .toVector
      .flatMap(_.links)
      .filter(_.kind == Goal.Link.Kind.Source)
      .flatMap(link => Citekey.lift.parsed(link.ref).toOption)
      .distinct
      .sorted
