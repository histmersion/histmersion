package com.histmersion
package domain.automation.agents

import domain.kernel.creator.Creator
import domain.kernel.entity.{Id, IdSource}
import domain.kernel.problem.{Outcome, Problem, Problems}
import util.database.{SharedMemory, SharedState}
import util.jobs.RunJobs
import util.nonempty.NonEmptyVector
import util.runtime.{Live, Scope, Signal}

import munit.FunSuite

import java.time.{Clock, Duration, Instant, ZoneOffset}

final class DurableWorkerSuite extends FunSuite:
  import DurableWorkerSuite.*

  private given Creator = Creator.unrecorded

  test("H2: a failed resume check is reported and the worker keeps its lease and still executes queued runs"):
    val memory = SharedMemory()
    val clock = Clock.fixed(Instant.parse("2026-12-20T12:00:00Z"), ZoneOffset.UTC)
    val leases = LeaseService.InMemory(memory.cell(Map.empty), clock)
    val lease = leases
      .takeOver(Lease.Name.agents, Lease.Owner("holder:1"), Lease.Ttl(300L))
      .fold(problems => fail(problems.toString), identity)
    val runs = RunService.InMemory(
      Flaky(RunJobs.InMemory(memory.cell(Map.empty)), memory.cell(1)),
      leases,
      clock,
      IdSource.counting(clock.instant()),
      documents
    )
    val journal =
      StepJournal.InMemory(memory.cell(Vector.empty), runs, failures = failureDocuments, leases = leases)
    val ran = Signal[Unit]()
    val workflows = new Engine.Workflows:
      def pipelines: Set[RunJobs.Pipeline] = Set(RunJobs.Pipeline("scripted"))
      def run(record: RunService.Record, steps: RunSteps): Either[RunSteps.Halt, Unit] =
        ran.complete(())
        Right(())
    val engine = Engine(runs, journal, leases, workflows, clock, memory, errors, supervision)
    val queued = engine
      .start(
        lease,
        RunService.Request(RunJobs.Pipeline("scripted"), RunJobs.Target("t"), RunJobs.Document("{}"), RunJobs.Dry.No)
      )
      .fold(problems => fail(problems.toString), identity)
    val reported: SharedState[Vector[Problems]] = memory.cell(Vector.empty)
    val reporter = new DurableWorker.Reporter:
      def report(problems: Problems): Unit =
        val _ = reported.updateAndGet(_ :+ problems)
    val revocation = new RunToken.Revocation:
      def revoked(run: Id[RunJobs.Row]): Unit = ()
    Scope.supervised {
      val worker = DurableWorker(
        engine,
        summon[Scope],
        memory.cell(Some(lease)),
        revocation,
        reporter,
        Live.fixed(Lease.Keeper.Grace.of(Duration.ofSeconds(2)))
      )
      worker.tick()
      assertEquals(worker.holding, Lease.Keeper.Holding.Held)
      assertEquals(reported.get(), Vector(NonEmptyVector.one(Transient)))
      assert(ran.await(Duration.ofSeconds(15)).isDefined, "the queued run was not executed")
      assertEquals(worker.stop(Lease.Keeper.Grace.of(Duration.ofSeconds(2))), Right(()))
      assertEquals(worker.holding, Lease.Keeper.Holding.Idle)
    }
    assert(runs.found(queued.row.id).isRight)

object DurableWorkerSuite:
  case object Transient extends Problem:
    def outcome: Outcome = Outcome.Unavailable

  final private class Flaky(stored: RunJobs, failures: SharedState[Int]) extends RunJobs:
    def insert(row: RunJobs.Row)(using Creator): Either[Problems, RunJobs.Row] = stored.insert(row)
    def found(id: Id[RunJobs.Row]): Either[Problems, RunJobs.Row] = stored.found(id)
    def locked(id: Id[RunJobs.Row])(using Creator): Either[Problems, RunJobs.Row] = stored.locked(id)
    def listed: Either[Problems, Vector[RunJobs.Row]] = stored.listed
    def recent(statuses: Set[RunJobs.Status], since: RunJobs.Stamp): Either[Problems, Vector[RunJobs.Row]] =
      stored.recent(statuses, since)
    def latest(
        pipeline: RunJobs.Pipeline,
        target: RunJobs.Target,
        excluded: Set[RunJobs.Status],
        dry: RunJobs.Dry
    ): Either[Problems, Option[RunJobs.Row]] = stored.latest(pipeline, target, excluded, dry)
    def matching(
        status: RunJobs.Status,
        limit: RunJobs.Limit,
        pipelines: Option[Set[RunJobs.Pipeline]]
    ): Either[Problems, Vector[RunJobs.Row]] = stored.matching(status, limit, pipelines)
    def due(asked: RunJobs.Due): Either[Problems, RunJobs.Found] =
      val left = failures.get()
      if left > 0 then
        failures.set(left - 1)
        Left(NonEmptyVector.one(Transient))
      else stored.due(asked)
    def every(status: RunJobs.Status): Either[Problems, RunJobs.Found] = stored.every(status)
    def counted(statuses: Set[RunJobs.Status]): Either[Problems, Map[RunJobs.Status, RunJobs.Count]] =
      stored.counted(statuses)
    def transition(row: RunJobs.Row, expected: RunJobs.Status)(using Creator): Either[Problems, RunJobs.Row] =
      stored.transition(row, expected)

  private def documents: RunService.Documents = new RunService.Documents:
    def canonical(document: RunJobs.Document): Either[Problems, RunJobs.Document] = Right(document)

  private def failureDocuments: StepJournal.Failures = new StepJournal.Failures:
    def written(error: StepAttempt.Error): RunJobs.Entries = RunJobs.Entries.lift.carried(error)
    def read(document: RunJobs.Entries): Option[StepAttempt.Error] = Some(StepAttempt.Error.lift.carried(document))

  private def supervision: Live[RunWatchdog.Settings] = Live.fixed(
    RunWatchdog.Settings(
      stall = Duration.ofDays(1),
      resume = Duration.ofMinutes(1),
      maximum = RunWatchdog.Maximum(3),
      heartbeat = Duration.ofSeconds(30),
      interruptedResume = Duration.ofMinutes(1)
    )
  )

  private def errors: RunErrors = new RunErrors:
    def failed(problems: Problems): StepAttempt.Error = StepAttempt.Error("the code step failed")
    def entries(problems: Problems): RunJobs.Entries =
      RunJobs.Entries.lift.carried(StepAttempt.Error("the code step failed"))
    def unexpected(failure: Throwable): Problems = throw failure
    def interrupted: RunJobs.Entries = RunJobs.Entries("[]")
    def halted(halt: RunSteps.Halt): RunJobs.Entries = RunJobs.Entries("[]")
