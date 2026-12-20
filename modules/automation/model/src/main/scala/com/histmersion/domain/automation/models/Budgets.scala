package com.histmersion
package domain.automation.models

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

final case class Budgets(
    dailyUsd: Budgets.Usd,
    monthlyUsd: Budgets.Usd,
    run: Budgets.PerRun,
    cacheRead: ReservingClient.Weight,
    overhead: Usage.Tokens
) derives CanEqual

object Budgets:
  type Usd = Usd.T
  object Usd extends Newtype[BigDecimal, Pure]:
    private[models] def amount(usd: Usd): BigDecimal = unwrap(usd)
    private[models] def of(amount: BigDecimal): Usd = carry(amount)

  type RunId = RunId.T
  object RunId extends Newtype[String, Pure]

  final case class PerRun(usd: Usd, tokens: Usage.Tokens) derives CanEqual

  final case class Run(id: RunId, caps: PerRun) derives CanEqual
