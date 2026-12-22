package com.histmersion
package server

import domain.automation.agents.{RunPrograms, RunService, StepJournal, StepTokens}
import domain.automation.models.{Admissions, Budgets, ModelClients, Price, ReservingClients, Usage}
import domain.kernel.problem.Problems

import java.time.Clock

final class RunBudgetClients(
    clients: ModelClients,
    admissions: Admissions,
    settings: ReservingClients.Settings,
    clock: Clock,
    journal: StepJournal
) extends RunPrograms.Clients:
  def forRun(record: RunService.Record): Either[Problems, ModelClients] =
    settings.spending match
      case Left(problems) => Left(problems)
      case Right(priced)  =>
        val specification = record.row.specification
        val caps = Budgets.PerRun(
          specification.budgetUsd.map(Budgets.Usd.lift.carried(_)).getOrElse(Budgets.Usd.lift.carried(Price.Usd.none)),
          specification.budgetTokens.map(Usage.Tokens.lift.carried(_)).getOrElse(Usage.Tokens.none)
        )
        val run = Budgets.Run(Budgets.RunId.lift.carried(StepTokens.run(record.row.id)), caps)
        val recovered = for
          steps <- journal.spending(record.row.id)
          history <- priced.runHistory(run.id, steps)
        yield history
        recovered match
          case Left(problems) => Left(problems)
          case Right(history) =>
            admissions.recover(priced.runCaps(run), history)
            Right(
              ReservingClients(
                clients,
                admissions,
                settings,
                Some(run),
                clock
              )
            )
