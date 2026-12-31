package com.histmersion
package server

import domain.automation.agents.{AgentRole, Engine, RunControllers, RunSelection, RunService, RunSupervisor}
import domain.automation.models.ReservingClients
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import domain.library.Citekey
import domain.library.workflows.AutoEnrichment
import util.jobs.RunJobs
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*

final class RunEnrichmentDispatch(
    engine: Engine,
    supervisor: RunSupervisor,
    selection: RunSelection,
    spending: ReservingClients.Settings
) extends AutoEnrichment.Dispatch:
  def ready(): Either[Problems, Unit] = selection.forRole(AgentRole.Extractor).map(_ => ())

  def start(citekey: Citekey, creator: Creator)(using
      grant: Granted.LibraryWrite
  ): Either[Problems, AutoEnrichment.Queued] =
    for
      priced <- spending.spending
      lease <- supervisor.lease.toRight(NonEmptyVector.one(RunControllers.Refused.Unavailable))
      queued <- engine.start(
        lease,
        RunService.Request(
          RunJobs.Pipeline("enrich-source"),
          RunJobs.Target.lift.carried(citekey),
          RunJobs.Document("{}"),
          RunJobs.Dry.No,
          starter = Some(grant.principal),
          specification = RunJobs.Specification.empty
            .modify(_.origin)
            .setTo(Some(RunJobs.Origin("ingest")))
            .modify(_.budgetUsd)
            .setTo(Some(RunJobs.BudgetUsd.lift.carried(priced.budgets.run.usd)))
            .modify(_.budgetTokens)
            .setTo(Some(RunJobs.BudgetTokens.lift.carried(priced.budgets.run.tokens)))
        )
      )(using creator)
    yield
      supervisor.awaken()
      AutoEnrichment.Queued.Run(queued.row.id)
