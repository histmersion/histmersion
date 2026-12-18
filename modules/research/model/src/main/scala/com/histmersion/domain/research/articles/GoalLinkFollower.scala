package com.histmersion
package domain.research.articles

import domain.automation.goals.GoalService
import domain.automation.subjects.{Goal, Subject}
import domain.kernel.database.WriteTx
import domain.kernel.problem.Problems

final class GoalLinkFollower(goals: GoalService.References) extends Article.Rename.Follower:
  def followed(from: Slug, to: Slug)(using WriteTx): Either[Problems, Unit] =
    goals
      .followed(Goal.Link.Kind.Article, from = Subject.lift.carried(from), to = Subject.lift.carried(to))
      .map(_ => ())
