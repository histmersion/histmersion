package com.histmersion
package domain.automation.agents

import domain.automation.models.{ModelRef, Price, Usage}

final case class StepSummary(usage: Usage, cost: Price.Usd, models: Set[ModelRef.Wire]) derives CanEqual

object StepSummary:
  def empty: StepSummary = StepSummary(Usage.none, Price.Usd.none, Set.empty)

  def of(attempts: Vector[StepAttempt]): StepSummary = StepSummary(
    Usage.total(attempts.map(_.usage)),
    attempts.foldLeft(Price.Usd.none)((sum, attempt) => sum + attempt.cost),
    attempts.flatMap(attempt => attempt.actualModel.orElse(attempt.model)).toSet
  )
