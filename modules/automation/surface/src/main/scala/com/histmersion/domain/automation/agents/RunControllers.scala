package com.histmersion
package domain.automation.agents

import api.automation.agents.{AgentState, RunInfo}
import api.automation.models.ProbeInfo
import domain.automation.models.{Budgets, ModelRef}
import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.principal.Principal
import domain.kernel.problem.{Outcome, Problem, Problems}
import operations.registry.RequestedCreator
import util.jobs.RunJobs
import util.nonempty.NonEmptyVector
import util.runtime.Live

import hearth.kindlings.optics.syntax.*
import io.scalaland.chimney.Transformer
import io.scalaland.chimney.dsl.*

final class RunControllers(
    runs: RunService,
    journal: StepJournal,
    engine: Engine,
    supervisor: RunSupervisor,
    budgets: RunControllers.Defaults,
    limits: Live[Scratch.Limits]
):
  def start(asked: RunInfo.Start, starter: Principal)(using Creator): Either[Problems, RunInfo] =
    for
      _ <- RunControllers.budget(asked.budgetUsd, asked.budgetTokens)
      params <- AgentStateControllers.document(
        AgentState.Value.lift.carried(asked.params.getOrElse(RunInfo.Document("{}"))),
        limits.current
      )
      caps <- budgets.defaults(RunJobs.Pipeline.lift.carried(asked.pipeline))
      lease <- held
      record <- engine.start(
        lease,
        RunService.Request(
          pipeline = RunJobs.Pipeline.lift.carried(asked.pipeline),
          target = RunJobs.Target.lift.carried(asked.target),
          params = RunJobs.Document.lift.carried(params),
          dry = if asked.dryRun.contains(RunInfo.Dry(literal = true)) then RunJobs.Dry.Yes else RunJobs.Dry.No,
          starter = Some(starter),
          specification = RunJobs.Specification.empty
            .modify(_.model)
            .setTo(asked.model.map(RunJobs.Model.lift.carried(_)))
            .modify(_.budgetUsd)
            .setTo(
              Some(
                asked.budgetUsd
                  .map(RunJobs.BudgetUsd.lift.carried(_))
                  .getOrElse(RunJobs.BudgetUsd.lift.carried(caps.usd))
              )
            )
            .modify(_.budgetTokens)
            .setTo(
              Some(
                asked.budgetTokens
                  .map(RunJobs.BudgetTokens.lift.carried(_))
                  .getOrElse(RunJobs.BudgetTokens.lift.carried(caps.tokens))
              )
            )
            .modify(_.acquireItem)
            .setTo(asked.acquireItem.map(RunJobs.AcquireItem.lift.carried(_)))
            .modify(_.goal)
            .setTo(asked.goal.map(RunJobs.Goal.lift.carried(_)))
            .modify(_.parent)
            .setTo(asked.parent.map(Id.lift[RunJobs.Row].carried(_)))
            .modify(_.origin)
            .setTo(Some(RunJobs.Origin("person")))
        )
      )
      answer <- shown(record)
    yield
      supervisor.awaken()
      answer

  def list(
      status: Option[RunInfo.Status],
      pipeline: Option[RunInfo.Pipeline],
      goal: Option[RunInfo.Goal]
  ): Either[Problems, Vector[RunInfo]] =
    val states = status.toVector.flatMap(RunInfo.Status.alternatives)
    val unknown = states.find(value => RunState.parsed(RunState.Wire.lift.carried(value)).isEmpty)
    unknown match
      case Some(value) => Left(NonEmptyVector.one(RunControllers.Refused.UnknownStatus(value)))
      case None        =>
        runs.listed.flatMap { records =>
          val matching = records.filter(record =>
            (states.isEmpty || states.exists(value => RunJobs.Status.lift.carried(value) == record.row.status)) &&
              pipeline.forall(value => RunJobs.Pipeline.lift.carried(value) == record.row.pipeline) &&
              goal.forall(value => record.row.specification.goal.contains(RunJobs.Goal.lift.carried(value)))
          )
          journal
            .summaries(matching.map(_.row.id))
            .map(summaries =>
              matching.map(record => RunControllers.wire(record, summaries.getOrElse(record.row.id, StepSummary.empty)))
            )
        }

  def show(id: RunInfo.Id): Either[Problems, RunInfo.Detail] =
    for
      record <- runs.found(Id.lift[RunJobs.Row].carried(id))
      attempts <- journal.attempts(record.row.id)
    yield RunInfo.Detail(RunControllers.wire(record, attempts), attempts.map(RunControllers.step))

  def state(id: RunInfo.Id): Either[Problems, RunInfo] = runs.found(Id.lift[RunJobs.Row].carried(id)).flatMap(shown)

  def compare(ids: Vector[RunInfo.Id]): Either[Problems, RunInfo.StatusReply] =
    for
      _ <- Either.cond(
        ids.distinct.size >= 2 && ids.distinct.size == ids.size,
        (),
        NonEmptyVector.one(RunControllers.Refused.Comparison)
      )
      details <- ids.foldLeft[Either[Problems, Vector[RunInfo.Detail]]](Right(Vector.empty))((before, id) =>
        for done <- before; next <- show(id) yield done :+ next
      )
      _ <- Either.cond(
        details.map(value => (value.run.pipeline, value.run.target)).distinct.size == 1,
        (),
        NonEmptyVector.one(RunControllers.Refused.Comparison)
      )
    yield RunInfo.StatusReply(details)

  def status(asked: RunInfo.StatusQuery): Either[Problems, RunInfo.StatusReply] =
    if asked.compare.nonEmpty then compare(asked.compare)
    else
      asked.id match
        case Some(id) => show(id).map(value => RunInfo.StatusReply(Vector(value)))
        case None     =>
          list(asked.status, asked.pipeline, asked.goal).map(values =>
            RunInfo.StatusReply(values.map(value => RunInfo.Detail(value, Vector.empty)))
          )

  def control(id: RunInfo.Id, action: Engine.Action, asked: RunInfo.Resume)(using Creator): Either[Problems, RunInfo] =
    for
      _ <- RunControllers.budget(asked.budgetUsd, asked.budgetTokens)
      lease <- held
      record <- engine.control(
        lease,
        Id.lift[RunJobs.Row].carried(id),
        action,
        Engine.Budget(
          asked.budgetUsd.map(RunJobs.BudgetUsd.lift.carried(_)),
          asked.budgetTokens.map(RunJobs.BudgetTokens.lift.carried(_))
        )
      )
      answer <- shown(record)
    yield
      supervisor.awaken()
      answer

  private def held: Either[Problems, Lease] =
    supervisor.lease.toRight(NonEmptyVector.one(RunControllers.Refused.Unavailable))

  private def shown(record: RunService.Record): Either[Problems, RunInfo] =
    journal
      .summaries(Vector(record.row.id))
      .map(summaries => RunControllers.wire(record, summaries.getOrElse(record.row.id, StepSummary.empty)))

object RunControllers:
  private given Transformer[Id[RunJobs.Row], RunInfo.Id] = value => RunInfo.Id.lift.carried(value)
  private given Transformer[RunJobs.Stamp, RunInfo.At] = value => RunInfo.At.lift.carried(value)
  private given Transformer[RunJobs.Entries, RunInfo.Document] = value => RunInfo.Document.lift.carried(value)
  private given Transformer[Checkpoint.Output, RunInfo.Document] = value => RunInfo.Document.lift.carried(value)
  private given Transformer[ModelRef.Wire, RunInfo.Model] = value => RunInfo.Model.lift.carried(value)
  private given Transformer[ToolName, RunInfo.Tool] = value => RunInfo.Tool.lift.carried(value)
  trait Defaults:
    def defaults(pipeline: RunJobs.Pipeline): Either[Problems, Budgets.PerRun]

  enum Refused extends Problem derives CanEqual:
    case Unavailable, Budget, Comparison
    case UnknownStatus(status: RunInfo.Status)
    def outcome: Outcome = this match
      case Unavailable                            => Outcome.Unavailable
      case Budget | Comparison | UnknownStatus(_) => Outcome.Usage

  private def budget(usd: Option[RunInfo.BudgetUsd], tokens: Option[RunInfo.BudgetTokens]): Either[Problems, Unit] =
    Either.cond(
      usd.forall(value => RunInfo.BudgetUsd.admitted(value).isDefined) && tokens.forall(value =>
        RunInfo.BudgetTokens.admitted(value).isDefined
      ),
      (),
      NonEmptyVector.one(Refused.Budget)
    )

  def wire(record: RunService.Record, attempts: Vector[StepAttempt]): RunInfo =
    wire(record, StepSummary.of(attempts))

  def wire(record: RunService.Record, summary: StepSummary): RunInfo =
    record.row
      .into[RunInfo]
      .withFieldComputed(_.context, _.specification.transformInto[RunInfo.Context])
      .withFieldComputed(_.observed, _.observed.transformInto[RunInfo.Observed])
      .withFieldComputed(_.creator, row => RequestedCreator.creation(row.creator))
      .withFieldComputed(
        _.dryRun,
        row => if row.dry == RunJobs.Dry.Yes then RunInfo.Dry(literal = true) else RunInfo.Dry(literal = false)
      )
      .withFieldConst(_.usage, summary.usage.transformInto[ProbeInfo.Usage])
      .withFieldConst(_.costUsd, ProbeInfo.Usd.lift.carried(summary.cost))
      .withFieldRenamed(_.created, _.createdAt)
      .withFieldRenamed(_.updated, _.updatedAt)
      .transform

  def step(attempt: StepAttempt): RunInfo.Step = attempt
    .into[RunInfo.Step]
    .withFieldComputed(_.seq, _.checkpoint.seq.transformInto[RunInfo.Seq])
    .withFieldComputed(_.name, _.checkpoint.name.transformInto[RunInfo.Name])
    .withFieldComputed(
      _.status,
      value => StepState.wire(value.checkpoint.state).fold(RunInfo.Status("pending"))(RunInfo.Status.lift.carried(_))
    )
    .withFieldComputed(_.output, _.checkpoint.output.transformInto[RunInfo.Document])
    .withFieldComputed(_.kind, value => RunInfo.Kind.lift.carried(value.kind.wire))
    .withFieldRenamed(_.cost, _.costUsd)
    .transform
