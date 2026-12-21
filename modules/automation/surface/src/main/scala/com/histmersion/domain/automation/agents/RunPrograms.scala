package com.histmersion
package domain.automation.agents

import domain.automation.models.{ModelClients, ReservingClients}
import domain.automation.workflows.Contributions
import domain.kernel.entity.Id
import domain.kernel.principal.Principal
import domain.kernel.problem.{Outcome, Problem, Problems}
import operations.grant.Authorizer
import util.jobs.RunJobs
import util.nonempty.NonEmptyVector

import scala.caps.SharedCapability

final class RunPrograms[C^, P^](
    programs: Vector[RunProgram^{P}],
    principals: RunPrograms.Principals,
    contributed: Contributions[C],
    authorizer: Authorizer,
    tokens: StepTokens,
    clients: RunPrograms.Clients,
    spending: ReservingClients.Settings,
    whole: RunModels.Whole
) extends Engine.Workflows:
  def pipelines: Set[RunJobs.Pipeline] = programs.map(_.pipeline).toSet

  def run(record: RunService.Record, steps: RunSteps): Either[RunSteps.Halt, Unit] =
    for
      program <- programs
        .find(_.pipeline == record.row.pipeline)
        .toRight(RunSteps.Halt.Fail(NonEmptyVector.one(Engine.Refused.UnknownPipeline(record.row.pipeline))))
      starter <- principals.starter(record).left.map(RunSteps.Halt.Pause(_))
      models <- clients.forRun(record).left.map(RunSteps.Halt.Pause(_))
      result <- program.run(
        record,
        steps,
        RunModels(record, steps, starter, contributed, authorizer, tokens, models, spending, whole)
      )(using record.row.creator)
    yield result

object RunPrograms:
  enum Refused extends Problem derives CanEqual:
    case StarterMissing(run: Id[RunJobs.Row])
    def outcome: Outcome = Outcome.Refused

  trait Clients extends SharedCapability:
    def forRun(record: RunService.Record): Either[Problems, ModelClients]

  trait Principals extends SharedCapability:
    def starter(record: RunService.Record): Either[Problems, Principal]
