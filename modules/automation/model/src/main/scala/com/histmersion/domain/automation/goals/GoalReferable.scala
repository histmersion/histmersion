package com.histmersion
package domain.automation.goals

import domain.automation.subjects.Goal
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import util.identity.{Record, Referable, Reference}

final class GoalReferable(goals: GoalService) extends Referable.Owner:
  def kind: Reference.Kind = Reference.Kind.Goal

  def known(keys: Set[Reference.Key], uids: Set[Id[Record]]): Either[Problems, Referable.Known] =
    val slugs = keys.map(Goal.Slug.lift.carried(_))
    goals.snapshot.map { state =>
      val aliases = state.aliases.filter(alias => slugs(alias.alias))
      val wanted = uids ++ aliases.map(_.goalUid)
      val live = state.goals.filter(goal => slugs(goal.goal.slug) || wanted(goal.mark.uid))
      val current = state.goals.map(goal => goal.mark.uid -> goal.goal.slug).toMap
      Referable.Known(
        live = live
          .map(goal =>
            Reference.Key.lift.carried(goal.goal.slug) -> Referable.Kept(
              uid = Some(goal.mark.uid),
              title = Reference.Label.lift.carried(goal.goal.title)
            )
          )
          .toMap,
        aliases = aliases
          .flatMap(alias =>
            current
              .get(alias.goalUid)
              .map(now => Reference.Key.lift.carried(alias.alias) -> Reference.Key.lift.carried(now))
          )
          .toMap
      )
    }
