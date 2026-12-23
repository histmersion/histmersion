package com.histmersion
package domain.automation.agents

import domain.automation.models.{ModelClients, ModelStep, ReservingClients}
import domain.automation.workflows.Contributions
import domain.kernel.entity.Id
import domain.kernel.principal.Principal
import domain.kernel.problem.{Outcome, Problem, Problems}
import operations.grant.Authorizer
import util.jobs.RunJobs
import util.nonempty.NonEmptyVector
import util.runtime.Live

import hearth.kindlings.optics.syntax.*

import scala.caps.SharedCapability

final class RunPrograms[C^, P^](
    programs: Vector[RunProgram^{P}],
    principals: RunPrograms.Principals,
    contributed: Contributions[C],
    authorizer: Authorizer,
    tokens: StepTokens,
    clients: RunPrograms.Clients,
    spending: ReservingClients.Settings,
    whole: RunModels.Whole,
    limits: Live[ModelStep.Limits],
    selection: RunSelection.Attempts,
    options: Option[RunOptions.Reader] = None,
    admission: RunAdmission
) extends Engine.Workflows:
  def pipelines: Set[RunJobs.Pipeline] = programs.map(_.pipeline).toSet
  override def specification(request: RunService.Request): RunJobs.Specification =
    contributed.workflows
      .find(definition => RunJobs.Pipeline.lift.carried(definition.id) == request.pipeline)
      .fold(request.specification)(definition => definition.target.specification(request.target, request.specification))

  override def validate(request: RunService.Request): Either[Problems, RunService.Request] =
    for
      _ <- options.fold[Either[Problems, Unit]](Right(()))(_.read(request.params).map(_ => ()))
      targeted <- admission.admitted(request, contributed.workflows)
      admitted <- programs
        .find(_.pipeline == targeted.pipeline)
        .fold[Either[Problems, RunService.Request]](Right(targeted))(_.admitted(targeted))
    yield admitted
  override def version(pipeline: RunJobs.Pipeline): Option[RunJobs.Version] =
    programs.find(_.pipeline == pipeline).map(_.version)

  def run(record: RunService.Record, steps: RunSteps): Either[RunSteps.Halt, Unit] =
    for
      program <- programs
        .find(_.pipeline == record.row.pipeline)
        .toRight(RunSteps.Halt.Fail(NonEmptyVector.one(Engine.Refused.UnknownPipeline(record.row.pipeline))))
      _ <- record.row.specification.version match
        case Some(stored) if stored != program.version =>
          Left(
            RunSteps.Halt.Fail(
              NonEmptyVector.one(
                RunPrograms.Refused.PipelineChanged(
                  record.row.id,
                  stored = stored,
                  current = program.version
                )
              )
            )
          )
        case Some(_) | None => Right(())
      starter <- principals.starter(record).left.map(RunSteps.Halt.Pause(_))
      started = record.modify(_.row.starter).setTo(Some(starter))
      models <- clients.forRun(started).left.map(RunSteps.Halt.Pause(_))
      result <- program.run(
        started,
        steps,
        RunModels(started, steps, starter, contributed, authorizer, tokens, models, spending, whole, limits, selection)
      )(using started.row.creator)
    yield result

object RunPrograms:
  enum Refused extends Problem derives CanEqual:
    case StarterMissing(run: Id[RunJobs.Row])
    case PipelineChanged(run: Id[RunJobs.Row], stored: RunJobs.Version, current: RunJobs.Version)
    def outcome: Outcome = this match
      case StarterMissing(_)        => Outcome.Refused
      case PipelineChanged(_, _, _) => Outcome.Conflict

  trait Clients extends SharedCapability:
    def forRun(record: RunService.Record): Either[Problems, ModelClients]

  trait Principals extends SharedCapability:
    def starter(record: RunService.Record): Either[Problems, Principal]
