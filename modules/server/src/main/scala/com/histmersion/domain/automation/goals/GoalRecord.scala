package com.histmersion
package domain.automation.goals

import com.histmersion.api.automation.Goal

import java.time.Instant
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.Layer, "pending G7 (separate types per layer)")
final private[automation] case class GoalRecord(
    goal: Goal,
    plan: Option[GoalRecord.Plan],
    planApprovedAt: Option[Instant],
    budgetUsd: Option[BigDecimal],
    createdAt: Instant,
    updatedAt: Instant
)

private[automation] object GoalRecord:
  type Plan = Plan.T
  object Plan extends Newtype[String, Pure]
