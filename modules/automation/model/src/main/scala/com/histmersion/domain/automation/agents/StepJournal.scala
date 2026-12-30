package com.histmersion
package domain.automation.agents

import domain.automation.models.{Price, Spend, Spending, Usage}
import domain.kernel.creator.Creator
import domain.kernel.database.{ReadTx, Transactor, WriteTx}
import domain.kernel.entity.Id
import domain.kernel.problem.{Outcome, Problem, Problems}
import kernel.Newtype
import util.database.SharedState
import util.jobs.RunJobs
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

trait StepJournal:
  def attempts(run: Id[RunJobs.Row]): Either[Problems, Vector[StepAttempt]]
  def spending(run: Id[RunJobs.Row]): Either[Problems, Vector[Spending.Step]]
  def prune(lease: Lease, before: RunJobs.Stamp)(using Creator): Either[Problems, StepJournal.Pruned]
  def summaries(runs: Vector[Id[RunJobs.Row]]): Either[Problems, Map[Id[RunJobs.Row], StepSummary]]
  def managed(
      managers: Set[RunJobs.Manager],
      since: RunJobs.Stamp
  ): Either[Problems, Map[RunJobs.Manager, StepJournal.Spent]]
  def record(lease: Lease, attempt: StepAttempt)(using Creator): Either[Problems, StepAttempt]

object StepJournal:
  final case class Spent(usd: Price.Usd, tokens: Usage.Tokens) derives CanEqual

  object Spent:
    def none: Spent = Spent(Price.Usd.none, Usage.Tokens.none)

    def of(attempts: Vector[StepAttempt]): Spent = Spent(
      usd = Price.Usd.total(attempts.map(_.cost)),
      tokens = attempts.foldLeft(Usage.Tokens.none)((sum, attempt) => sum + attempt.usage.input + attempt.usage.output)
    )

  type Pruned = Pruned.T
  object Pruned extends Newtype[Int, Pure]:
    private[agents] def counted(count: Int): Pruned = carry(count)

  trait Failures:
    def written(error: StepAttempt.Error): RunJobs.Entries
    def read(document: RunJobs.Entries): Option[StepAttempt.Error]

  trait Repository:
    def attempts(run: Id[RunJobs.Row])(using ReadTx): Either[Problems, Vector[StepAttempt]]
    def spending(run: Id[RunJobs.Row])(using ReadTx): Either[Problems, Vector[Spending.Step]]
    def prune(before: RunJobs.Stamp)(using WriteTx): Either[Problems, Pruned]
    def summaries(runs: Vector[Id[RunJobs.Row]])(using ReadTx): Either[Problems, Map[Id[RunJobs.Row], StepSummary]]
    def managed(managers: Set[RunJobs.Manager], since: RunJobs.Stamp)(using
        ReadTx
    ): Either[Problems, Map[RunJobs.Manager, Spent]]
    def record(attempt: StepAttempt)(using WriteTx): Either[Problems, StepAttempt]

  enum Refused extends Problem derives CanEqual:
    case NotRunning(run: Id[RunJobs.Row])
    case Concurrent(run: Id[RunJobs.Row], seq: Checkpoint.Seq)
    case Unfinished(run: Id[RunJobs.Row], seq: Checkpoint.Seq)
    case RepeatedMessage(run: Id[RunJobs.Row], seq: Checkpoint.Seq)
    case MalformedError(run: Id[RunJobs.Row], seq: Checkpoint.Seq)
    case ModelMissing(run: Id[RunJobs.Row])

    def outcome: Outcome = this match
      case MalformedError(_, _)                                                        => Outcome.Refused
      case ModelMissing(_)                                                             => Outcome.Fault
      case NotRunning(_) | Concurrent(_, _) | Unfinished(_, _) | RepeatedMessage(_, _) => Outcome.Conflict

  def apply(
      transactor: Transactor,
      repository: Repository,
      runs: RunService,
      failures: Failures,
      leases: LeaseService
  ): StepJournal =
    Implementation(transactor, repository, runs, failures, leases)

  final private class Implementation(
      transactor: Transactor,
      repository: Repository,
      runs: RunService,
      failures: Failures,
      leases: LeaseService
  ) extends StepJournal:
    def attempts(run: Id[RunJobs.Row]): Either[Problems, Vector[StepAttempt]] =
      transactor.read(repository.attempts(run))

    def spending(run: Id[RunJobs.Row]): Either[Problems, Vector[Spending.Step]] =
      transactor.read(repository.spending(run))

    def prune(lease: Lease, before: RunJobs.Stamp)(using Creator): Either[Problems, Pruned] =
      leases.fenced(lease)(transactor.write(repository.prune(before)))

    def summaries(runs: Vector[Id[RunJobs.Row]]): Either[Problems, Map[Id[RunJobs.Row], StepSummary]] =
      transactor.read(repository.summaries(runs))

    def managed(managers: Set[RunJobs.Manager], since: RunJobs.Stamp): Either[Problems, Map[RunJobs.Manager, Spent]] =
      if managers.isEmpty then Right(Map.empty) else transactor.read(repository.managed(managers, since))

    def record(lease: Lease, attempt: StepAttempt)(using Creator): Either[Problems, StepAttempt] =
      runs.publishing(lease, attempt.run) { run =>
        for
          before <- attempts(attempt.run)
          _ <- checked(run, before, attempt)
          normalized <- canonical(attempt, runs, failures)
          written <- transactor.write(repository.record(StepAttempt.orderedTrace(normalized)))
        yield written
      }

  final class InMemory(
      state: SharedState[Vector[StepAttempt]],
      runs: RunService,
      failures: Failures,
      leases: LeaseService
  ) extends StepJournal:
    def attempts(run: Id[RunJobs.Row]): Either[Problems, Vector[StepAttempt]] =
      Right(StepAttempt.ordered(state.get().filter(_.run == run)))

    def prune(lease: Lease, before: RunJobs.Stamp)(using Creator): Either[Problems, Pruned] =
      leases.fenced(lease) {
        val existing = state.get()
        val removed = existing.filter(attempt => summon[Ordering[RunJobs.Stamp]].lt(attempt.finished, before))
        state.set(
          existing.map(attempt =>
            if summon[Ordering[RunJobs.Stamp]].lt(attempt.finished, before) then
              attempt.modify(_.trace).setTo(Vector.empty)
            else attempt
          )
        )
        Right(Pruned.counted(removed.map(_.trace.size).sum))
      }

    def spending(run: Id[RunJobs.Row]): Either[Problems, Vector[Spending.Step]] =
      attempts(run).flatMap { attempts =>
        val selected = attempts.filter(_.kind == StepAttempt.Kind.Model)
        if selected.exists(_.model.isEmpty) then Left(NonEmptyVector.one(Refused.ModelMissing(run)))
        else
          Right(
            selected.flatMap(attempt =>
              attempt.model.map(model =>
                Spending.Step(model, Spend.At.lift.carried(attempt.finished), attempt.usage, attempt.cost)
              )
            )
          )
      }

    def summaries(runs: Vector[Id[RunJobs.Row]]): Either[Problems, Map[Id[RunJobs.Row], StepSummary]] =
      val selected = runs.toSet
      Right(
        state
          .get()
          .filter(attempt => selected.contains(attempt.run))
          .groupBy(_.run)
          .view
          .mapValues(StepSummary.of)
          .toMap
      )

    def managed(managers: Set[RunJobs.Manager], since: RunJobs.Stamp): Either[Problems, Map[RunJobs.Manager, Spent]] =
      val recent = state.get().filterNot(attempt => summon[Ordering[RunJobs.Stamp]].lt(attempt.finished, since))
      recent
        .map(_.run)
        .distinct
        .foldLeft[Either[Problems, Map[Id[RunJobs.Row], RunJobs.Manager]]](Right(Map.empty))((found, run) =>
          found.flatMap(known =>
            runs
              .found(run)
              .map(record =>
                record.row.specification.manager
                  .filter(managers.contains)
                  .fold(known)(manager => known.updated(run, manager))
              )
          )
        )
        .map(owners =>
          recent
            .flatMap(attempt => owners.get(attempt.run).map(_ -> attempt))
            .groupBy(_._1)
            .view
            .mapValues(owned => Spent.of(owned.map(_._2)))
            .toMap
        )

    def record(lease: Lease, attempt: StepAttempt)(using Creator): Either[Problems, StepAttempt] =
      runs.publishing(lease, attempt.run) { run =>
        for
          before <- attempts(attempt.run)
          _ <- checked(run, before, attempt)
          normalized <- canonical(attempt, runs, failures)
        yield
          val ordered = StepAttempt.orderedTrace(normalized)
          val _ = state.updateAndGet(_ :+ ordered)
          ordered
      }

  private def canonical(attempt: StepAttempt, runs: RunService, failures: Failures): Either[Problems, StepAttempt] =
    for
      output <- runs.canonical(RunJobs.Document.lift.carried(attempt.checkpoint.output))
      writes <- attempt.wouldWrite.fold[Either[Problems, Option[Checkpoint.Output]]](Right(None))(document =>
        runs
          .canonical(RunJobs.Document.lift.carried(document))
          .map(value => Some(Checkpoint.Output.lift.carried(value)))
      )
      failure <- attempt.errorEntries
        .orElse(attempt.error.map(failures.written))
        .fold[Either[Problems, Option[(RunJobs.Entries, StepAttempt.Error)]]](Right(None))(document =>
          runs.canonical(RunJobs.Document.lift.carried(document)).flatMap { normalized =>
            val entries = RunJobs.Entries.lift.carried(normalized)
            failures
              .read(entries)
              .toRight(NonEmptyVector.one(Refused.MalformedError(attempt.run, attempt.checkpoint.seq)))
              .map(error => Some((entries, error)))
          }
        )
    yield attempt
      .modify(_.checkpoint.output)
      .setTo(Checkpoint.Output.lift.carried(output))
      .modify(_.wouldWrite)
      .setTo(writes)
      .modify(_.error)
      .setTo(failure.map(_._2))
      .modify(_.errorEntries)
      .setTo(failure.map(_._1))

  private def checked(
      run: RunService.Record,
      before: Vector[StepAttempt],
      attempt: StepAttempt
  ): Either[Problems, Unit] =
    val same = before.filter(_.checkpoint.seq == attempt.checkpoint.seq)
    val next = StepState.Attempt.next(same.map(_.attempt).maxOption.getOrElse(StepState.Attempt.none))
    val refusal =
      if run.state != RunState.Running then Some(Refused.NotRunning(attempt.run))
      else if attempt.checkpoint.state == StepState.Pending then
        Some(Refused.Unfinished(attempt.run, attempt.checkpoint.seq))
      else if attempt.trace.map(_.n).distinct.size != attempt.trace.size then
        Some(Refused.RepeatedMessage(attempt.run, attempt.checkpoint.seq))
      else if attempt.attempt != next || same.exists(_.checkpoint.state == StepState.Done) then
        Some(Refused.Concurrent(attempt.run, attempt.checkpoint.seq))
      else None
    refusal.toLeft(()).left.map(NonEmptyVector.one(_))
