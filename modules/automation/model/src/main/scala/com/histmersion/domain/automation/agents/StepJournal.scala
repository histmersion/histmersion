package com.histmersion
package domain.automation.agents

import domain.automation.models.{Spend, Spending}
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
  def record(lease: Lease, attempt: StepAttempt)(using Creator): Either[Problems, StepAttempt]

object StepJournal:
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
