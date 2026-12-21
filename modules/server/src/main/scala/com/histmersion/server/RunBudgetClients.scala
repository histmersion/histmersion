package com.histmersion
package server

import domain.automation.agents.{RunPrograms, RunService, StepTokens}
import domain.automation.models.{Admissions, Budgets, ModelClients, Price, ReservingClients, Usage}
import domain.kernel.problem.Problems

import java.time.Clock

final class RunBudgetClients(
    clients: ModelClients,
    admissions: Admissions,
    settings: ReservingClients.Settings,
    clock: Clock
) extends RunPrograms.Clients:
  def forRun(record: RunService.Record): Either[Problems, ModelClients] =
    settings.spending match
      case Left(problems) => Left(problems)
      case Right(_)       =>
        val specification = record.row.specification
        val caps = Budgets.PerRun(
          specification.budgetUsd.map(Budgets.Usd.lift.carried(_)).getOrElse(Budgets.Usd.lift.carried(Price.Usd.none)),
          specification.budgetTokens.map(Usage.Tokens.lift.carried(_)).getOrElse(Usage.Tokens.none)
        )
        Right(
          ReservingClients(
            clients,
            admissions,
            settings,
            Some(Budgets.Run(Budgets.RunId.lift.carried(StepTokens.run(record.row.id)), caps)),
            clock
          )
        )
