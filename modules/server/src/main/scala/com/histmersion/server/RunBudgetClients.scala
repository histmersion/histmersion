package com.histmersion
package server

import domain.automation.agents.{RunPrograms, RunService, StepTokens}
import domain.automation.models.{Admissions, Budgets, ModelClients, ReservingClients}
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
      case Left(problems)  => Left(problems)
      case Right(spending) =>
        Right(
          ReservingClients(
            clients,
            admissions,
            settings,
            Some(Budgets.Run(Budgets.RunId.lift.carried(StepTokens.run(record.row.id)), spending.budgets.run)),
            clock
          )
        )
