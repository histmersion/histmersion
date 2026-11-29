package com.histmersion
package domain.automation.goals

import com.histmersion.api.exchange.Bundle

import com.histmersion.api.given
import com.histmersion.util.data.{DataOwner, TableName}
import com.histmersion.util.data.exchange.{BundleEntry, CarriedKind, ImportRank}

import hearth.kindlings.optics.syntax.*
import com.histmersion.lint.{tolerated, LintRule}

/** What a bundle carries of the goals: the goals (with their links and schedules) and their old slugs.
  *
  * The ranks are the import's order among every owner's steps: every rename before the rows that carry the new label;
  * the goals before their old slugs.
  */
@tolerated(LintRule.Layer, "pending G7 (separate types per layer)")
object GoalsCarried:

  private val Automation = DataOwner("automation")

  val goals: CarriedKind = CarriedKind.records[Bundle.Goal](
    Automation,
    Bundle.Kind.Goal,
    TableName("goals"),
    List(ImportRank(42).rows(GoalBundleRepo.goalRenamesIn), ImportRank(48).rows(GoalBundleRepo.goalsIn))
  )(scope => GoalBundleRepo.goals(scope).toList)(
    g => CarriedKind.RecordsClock.of(g.updatedAt),
    (es, ls) => es.modify(_.goals).setTo(ls)
  )

  val aliases: CarriedKind =
    CarriedKind.owned[Bundle.GoalAlias](
      Automation,
      BundleEntry("entities/goal-aliases.ndjson"),
      List(ImportRank(49).rows(GoalBundleRepo.goalAliasesIn))
    )(scope => GoalBundleRepo.goalAliases(scope).toList)(
      a => Some(CarriedKind.OwnedClock.of(a.createdAt)),
      (es, ls) => es.modify(_.goalAliases).setTo(ls)
    )
