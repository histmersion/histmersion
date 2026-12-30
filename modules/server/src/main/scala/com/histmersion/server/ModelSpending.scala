package com.histmersion
package server

import config.automation.SpendingConfig
import domain.automation.agents.RunToken
import domain.automation.models.{
  Admissions,
  ModelCooldownService,
  ModelSettings,
  ModelSettingsService,
  ModelStep,
  PlanPoolService,
  PlanRefresh,
  ReservingClients,
  Spend,
  Spending
}
import domain.kernel.database.Transactor
import domain.kernel.problem.Problems
import util.runtime.{Hot, Live}

import java.time.Clock

final class ModelSpending(
    budgets: Live[SpendingConfig.Read],
    val defaults: Live[ModelSettings.Defaults],
    val plans: Live[PlanRefresh.Settings],
    val probe: Live[PlanRefresh.Probe],
    val steps: Live[ModelStep.Limits],
    repository: ModelSettingsService.Repository,
    val pools: PlanPoolService,
    val cooldowns: ModelCooldownService,
    history: Spending.History,
    transactor: Transactor,
    clock: Clock,
    val tokenGrace: Live[RunToken.Grace]
):
  val saved: ModelSettingsService = ModelSettingsService(transactor, repository)

  def settings: ReservingClients.Settings = new ReservingClients.Settings:
    def spending: Either[Problems, Spending] = ModelSpending.this.spending

  def planSettings: PlanRefresh.Settings = plans.current

  def spending: Either[Problems, Spending] =
    saved.saved.flatMap(settings =>
      Spending.of(budgets.current.budgets, budgets.current.logins, settings, defaults.current)
    )

  def retained(using Hot.Pinned): Either[Problems, Spending] =
    val configured = budgets.retained
    val fallback = defaults.retained
    saved.saved.flatMap(settings => Spending.of(configured.budgets, configured.logins, settings, fallback))

  def admissions: Either[Problems, Admissions] =
    spending.flatMap(atStart =>
      transactor
        .read(history.since(atStart.since(Spend.At.now(clock))))
        .map(steps => Admissions.of(atStart.caps, atStart.history(steps)))
    )

  def restored(admissions: Admissions, transactor: Transactor): Either[Problems, Unit] =
    val configured = transactor
      .read(repository.saved)
      .flatMap(settings => Spending.of(budgets.current.budgets, budgets.current.logins, settings, defaults.current))
    ModelSpending.restored(admissions, configured, history, transactor, clock)

object ModelSpending:
  def restored(
      admissions: Admissions,
      configured: Either[Problems, Spending],
      history: Spending.History,
      transactor: Transactor,
      clock: Clock
  ): Either[Problems, Unit] =
    admissions.invalidate()
    for
      spending <- configured
      steps <- transactor.read(history.since(spending.since(Spend.At.now(clock))))
    yield admissions.replace(spending.caps, spending.history(steps))
