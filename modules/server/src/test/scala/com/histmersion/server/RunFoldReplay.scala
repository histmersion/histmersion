package com.histmersion
package server

import domain.automation.agents.{
  Checkpoint,
  Engine,
  Lease,
  LeaseService,
  RunService,
  RunState,
  RunSteps,
  StepAttempt,
  StepJournal,
  StepState,
  StepSummary
}
import domain.automation.models.Spending
import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import kernel.Newtype
import kernel.boundary.text.Show.shown
import util.database.SharedMemory
import util.jobs.RunJobs
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import munit.Assertions

import java.util.concurrent.atomic.AtomicInteger

object RunFoldReplay extends Assertions:
  private given Creator = Creator.unrecorded
  private def value[A](answer: Either[Problems, A]): A = answer.fold(problems => fail(problems.toString), identity)

  private object Text extends Newtype[String, Pure]:
    def output(value: Int): Checkpoint.Output = Checkpoint.Output.lift.carried(carry(value.toString))
    def progress(value: Int): RunJobs.Progress = RunJobs.Progress.lift.carried(carry(value.toString))
    def integer(output: Checkpoint.Output): Either[RunSteps.Feedback, Int] =
      unwrap(lift.carried(output)).toIntOption.toRight(RunSteps.Feedback("expected an integer fold state"))

  private def codec: RunSteps.Codec[Int] = new RunSteps.Codec[Int]:
    def read(output: Checkpoint.Output): Either[RunSteps.Feedback, Int] = Text.integer(output)
    def write(value: Int): Checkpoint.Output = Text.output(value)

  private def fold: RunSteps.Fold[Int, Int, Int] = new RunSteps.Fold[Int, Int, Int]:
    def inputs: Vector[Int] = Vector(1, 2, 3)
    def initial: Int = 0
    def state: RunSteps.Codec[Int] = codec
    def result: RunSteps.Codec[Int] = codec
    def decision(value: Int): RunSteps.Fold.Decision = RunSteps.Fold.Decision.More
    def finish(value: Int): Int = value

  private def started(runs: RunService, leases: LeaseService, dry: RunJobs.Dry): (Lease, RunService.Record) =
    val lease = value(leases.takeOver(Lease.Name.agents, Lease.Owner("fold:1"), Lease.Ttl(300L)))
    val queued = value(
      runs.start(
        lease,
        RunService.Request(
          RunJobs.Pipeline("scripted"),
          RunJobs.Target("fold"),
          RunJobs.Document("{}"),
          dry,
          starter = Some(Principal.Local)
        )
      )
    )
    lease -> value(runs.transition(lease, queued.row.id, expected = RunState.Queued, to = RunState.Running))

  private def steps(
      run: RunService.Record,
      holder: Lease,
      control: Engine.Control,
      runs: RunService,
      leases: LeaseService,
      journal: StepJournal,
      clock: LeaseServiceContract.Moving
  ): RunSteps =
    RunSteps(
      run,
      holder,
      runs,
      journal,
      leases,
      clock,
      SharedMemory().cell(Checkpoint.Seq.first),
      RunErrors(ServerAnswers(), RunServiceContract.ids(clock), RunErrors.Wording.none),
      control
    )

  def replay(
      runs: RunService,
      leases: LeaseService,
      journal: StepJournal,
      clock: LeaseServiceContract.Moving,
      dry: RunJobs.Dry
  ): Unit =
    val (lease, run) = started(runs, leases, dry)
    val reads = AtomicInteger(0)
    val control = Engine.Control()
    val stopped = steps(run, lease, control, runs, leases, journal, clock)
      .folded(Checkpoint.Name("ingest"), fold)(input =>
        val _ = reads.incrementAndGet()
        if input == 2 then control.request(RunSteps.Halt.Pause(NonEmptyVector.one(Engine.Refused.Requested)), None)
        Right(input)
      ) { (before, input, read, writes) =>
        writes
          .write(Text.output(input))(
            runs
              .observed(lease, run.row.id)(_.modify(_.progress).setTo(Some(Text.progress(before + read))))
              .map(_ => ())
          )(())
          .map(_ => before + read)
      }
    assert(stopped.isLeft)
    assertEquals(reads.get(), 2)
    val paused = value(runs.found(run.row.id))
    assertEquals(paused.row.observed.progress, if dry == RunJobs.Dry.Yes then None else Some(Text.progress(1)))
    assertEquals(paused.row.observed.continuation.map(_.offset), Some(RunJobs.Continuation.Offset(1)))
    assertEquals(value(journal.attempts(run.row.id)), Vector.empty)
    val next = value(leases.takeOver(Lease.Name.agents, Lease.Owner("fold:2"), Lease.Ttl(300L)))
    val _ = value(runs.reconcile(next))
    val _ = value(runs.transition(next, run.row.id, expected = RunState.Paused, to = RunState.Queued))
    val _ = value(runs.transition(next, run.row.id, expected = RunState.Queued, to = RunState.Running))
    def resumed: Either[RunSteps.Halt, Int] = steps(run, next, Engine.Control(), runs, leases, journal, clock)
      .folded(Checkpoint.Name("ingest"), fold)(input =>
        val _ = reads.incrementAndGet()
        Right(input)
      ) { (before, input, read, writes) =>
        writes
          .write(Text.output(input))(
            runs.observed(next, run.row.id)(_.modify(_.progress).setTo(Some(Text.progress(before + read)))).map(_ => ())
          )(())
          .map(_ => before + read)
      }
    assertEquals(resumed, Right(6))
    assertEquals(resumed, Right(6))
    assertEquals(reads.get(), 4)
    val finished = value(runs.found(run.row.id))
    assertEquals(finished.row.starter, Some(Principal.Local))
    assertEquals(finished.row.observed.continuation, None)
    assertEquals(finished.row.observed.progress, if dry == RunJobs.Dry.Yes then None else Some(Text.progress(6)))
    val recorded = value(journal.attempts(run.row.id))
    assertEquals(recorded.map(_.checkpoint.name), Vector(Checkpoint.Name("ingest")))
    assertEquals(recorded.map(_.checkpoint.output), Vector(Checkpoint.Output("6")))
    assertEquals(
      recorded.flatMap(_.wouldWrite).map(document => DataOracle.json(document.shown)),
      if dry == RunJobs.Dry.Yes then Vector(DataOracle.json("[1,2,3]")) else Vector.empty
    )

  def delivery(runs: RunService, leases: LeaseService, journal: StepJournal, clock: LeaseServiceContract.Moving): Unit =
    val (lease, run) = started(runs, leases, RunJobs.Dry.No)
    val reads = AtomicInteger(0)
    val delivered = AtomicInteger(0)
    val after = (total: Int) =>
      val saved = value(runs.found(run.row.id))
      assertEquals(saved.row.observed.progress, Some(Text.progress(total)))
      assertEquals(
        saved.row.observed.continuation.map(_.output),
        Some(RunJobs.Document.lift.carried(Text.output(total)))
      )
      if delivered.incrementAndGet() == 1 then Left(RunSteps.Halt.Pause(NonEmptyVector.one(Engine.Refused.Requested)))
      else Right(())
    def execute: Either[RunSteps.Halt, Int] = steps(run, lease, Engine.Control(), runs, leases, journal, clock)
      .folded(Checkpoint.Name("ingest"), fold, Some(after))(input =>
        val _ = reads.incrementAndGet()
        Right(input)
      ) { (before, _, read, _) =>
        runs
          .observed(lease, run.row.id)(_.modify(_.progress).setTo(Some(Text.progress(before + read))))
          .map(_ => before + read)
      }
    assert(execute.isLeft)
    assertEquals(reads.get(), 1)
    assertEquals(value(journal.attempts(run.row.id)), Vector.empty)
    assertEquals(execute, Right(6))
    assertEquals(reads.get(), 3)
    assertEquals(delivered.get(), 4)
    assertEquals(execute, Right(6))
    assertEquals(delivered.get(), 4)
    assertEquals(value(journal.attempts(run.row.id)).map(_.checkpoint.name), Vector(Checkpoint.Name("ingest")))

  def rollback(runs: RunService, leases: LeaseService, journal: StepJournal, clock: LeaseServiceContract.Moving): Unit =
    val (lease, run) = started(runs, leases, RunJobs.Dry.No)
    val failure: Problems = NonEmptyVector.one(Engine.Refused.Interrupted)
    val reads = AtomicInteger(0)
    val failed = steps(run, lease, Engine.Control(), runs, leases, journal, clock)
      .folded(Checkpoint.Name("ingest"), fold)(input =>
        val _ = reads.incrementAndGet()
        Right(input)
      ) { (before, _, read, _) =>
        runs
          .observed(lease, run.row.id)(_.modify(_.progress).setTo(Some(Text.progress(before + read))))
          .flatMap(_ => if read == 2 then Left(failure) else Right(before + read))
      }
    assert(failed.isLeft)
    val kept = value(runs.found(run.row.id))
    assertEquals(kept.row.observed.progress, Some(Text.progress(1)))
    assertEquals(kept.row.observed.continuation.map(_.offset), Some(RunJobs.Continuation.Offset(1)))
    val resumed = steps(run, lease, Engine.Control(), runs, leases, journal, clock)
      .folded(Checkpoint.Name("ingest"), fold)(input =>
        val _ = reads.incrementAndGet()
        Right(input)
      ) { (before, _, read, _) =>
        runs
          .observed(lease, run.row.id)(_.modify(_.progress).setTo(Some(Text.progress(before + read))))
          .map(_ => before + read)
      }
    assertEquals(resumed, Right(6))
    assertEquals(reads.get(), 4)
    assertEquals(value(runs.found(run.row.id)).row.observed.progress, Some(Text.progress(6)))
    assertEquals(value(journal.attempts(run.row.id)).map(_.checkpoint.state), Vector(StepState.Failed, StepState.Done))

  def checkpoint(
      runs: RunService,
      leases: LeaseService,
      journal: StepJournal,
      clock: LeaseServiceContract.Moving
  ): Unit =
    val (lease, run) = started(runs, leases, RunJobs.Dry.No)
    val rejected = new StepJournal:
      def attempts(id: Id[RunJobs.Row]): Either[Problems, Vector[StepAttempt]] = journal.attempts(id)
      def spending(id: Id[RunJobs.Row]): Either[Problems, Vector[Spending.Step]] = journal.spending(id)
      def prune(holder: Lease, before: RunJobs.Stamp)(using Creator): Either[Problems, StepJournal.Pruned] =
        journal.prune(holder, before)
      def summaries(ids: Vector[Id[RunJobs.Row]]): Either[Problems, Map[Id[RunJobs.Row], StepSummary]] =
        journal.summaries(ids)
      def managed(
          managers: Set[RunJobs.Manager],
          since: RunJobs.Stamp
      ): Either[Problems, Map[RunJobs.Manager, StepJournal.Spent]] = journal.managed(managers, since)
      def record(holder: Lease, attempt: StepAttempt)(using Creator): Either[Problems, StepAttempt] =
        if attempt.checkpoint.state == StepState.Done then
          Left(NonEmptyVector.one(StepJournal.Refused.Concurrent(attempt.run, attempt.checkpoint.seq)))
        else journal.record(holder, attempt)
    val reads = AtomicInteger(0)
    val failed = steps(run, lease, Engine.Control(), runs, leases, rejected, clock)
      .folded(Checkpoint.Name("ingest"), fold)(input =>
        val _ = reads.incrementAndGet()
        Right(input)
      ) { (before, _, read, _) =>
        runs
          .observed(lease, run.row.id)(_.modify(_.progress).setTo(Some(Text.progress(before + read))))
          .map(_ => before + read)
      }
    assert(failed.isLeft)
    val kept = value(runs.found(run.row.id))
    assertEquals(kept.row.observed.progress, Some(Text.progress(6)))
    assertEquals(kept.row.observed.continuation.map(_.offset), Some(RunJobs.Continuation.Offset(3)))
    val resumed = steps(run, lease, Engine.Control(), runs, leases, journal, clock)
      .folded(Checkpoint.Name("ingest"), fold)(input =>
        val _ = reads.incrementAndGet()
        Right(input)
      )((before, _, read, _) => Right(before + read))
    assertEquals(resumed, Right(6))
    assertEquals(reads.get(), 3)
    assertEquals(value(runs.found(run.row.id)).row.observed.continuation, None)
    assertEquals(value(journal.attempts(run.row.id)).map(_.checkpoint.state), Vector(StepState.Failed, StepState.Done))
