package com.histmersion
package domain.automation.agents

import domain.kernel.creator.Creator
import domain.kernel.entity.IdSource
import domain.kernel.problem.Problems
import util.database.SharedMemory
import util.jobs.RunJobs
import util.nonempty.NonEmptyVector
import util.runtime.Live

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.time.{Clock, Duration, Instant, ZoneOffset}

final class EngineSuite extends FunSuite:
  private given Creator = Creator.unrecorded
  private def value[A](result: Either[Problems, A]): A = result.fold(p => fail(p.toString), identity)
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
    def interrupted: RunJobs.Entries =
      RunJobs.Entries("""[{"group":"Run","case":"Interrupted","data":{},"text":"interrupted by a restart"}]""")
    def halted(halt: RunSteps.Halt): RunJobs.Entries = halt match
      case RunSteps.Halt.Pause(problems, _) if problems.toVector.contains(Engine.Refused.Interrupted) =>
        interrupted
      case RunSteps.Halt.Cancel | RunSteps.Halt.Fail(_) | RunSteps.Halt.Pause(_, _) | RunSteps.Halt.Wait(_) =>
        fail("the scripted engine produced an unexpected halt")

  test("a workflow refuses invalid parameters before a run or admission is created"):
    val clock = Clock.fixed(Instant.parse("2026-12-20T12:00:00Z"), ZoneOffset.UTC)
    val memory = SharedMemory()
    val leases = LeaseService.InMemory(memory.cell(Map.empty), clock)
    val lease = value(leases.takeOver(Lease.Name.agents, Lease.Owner("holder:1"), Lease.Ttl(300L)))
    val runs = RunService.InMemory(
      RunJobs.InMemory(memory.cell(Map.empty)),
      leases,
      clock,
      IdSource.counting(clock.instant()),
      documents
    )
    val journal = StepJournal.InMemory(memory.cell(Vector.empty), runs, failures = failureDocuments, leases = leases)
    val refused = NonEmptyVector.one(RunOptions.Refused.Unreadable)
    val workflows = new Engine.Workflows:
      def pipelines: Set[RunJobs.Pipeline] = Set(RunJobs.Pipeline("scripted"))
      override def validate(request: RunService.Request): Either[Problems, RunService.Request] = Left(refused)
      override def queued(record: RunService.Record): Either[Problems, Option[Engine.Admission]] =
        fail("invalid parameters reached admission")
      def run(record: RunService.Record, steps: RunSteps): Either[RunSteps.Halt, Unit] =
        fail("invalid parameters reached execution")
    val engine = Engine(runs, journal, leases, workflows, clock, memory, errors, supervision)
    assertEquals(
      engine.start(
        lease,
        RunService
          .Request(RunJobs.Pipeline("scripted"), RunJobs.Target("fixture"), RunJobs.Document("null"), RunJobs.Dry.No)
      ),
      Left(refused)
    )
    assertEquals(value(runs.listed), Vector.empty)

  test("cooperative pause preserves current activity; a hard stop rejects late activity and cancel wins"):
    val clock = Clock.fixed(Instant.parse("2026-12-20T12:00:00Z"), ZoneOffset.UTC)
    val control = Engine.Control()
    val first = RunJobs.Stamp.now(clock)
    val next = RunJobs.Stamp.after(first, Duration.ofSeconds(1))
    val late = RunJobs.Stamp.after(next, Duration.ofSeconds(1))
    control.entered(Checkpoint.Seq.first, first)
    control.request(RunSteps.Halt.Pause(NonEmptyVector.one(Engine.Refused.Requested)), None)
    assert(control.admitted.isLeft)
    assert(control.continuing.isRight)
    control.beat(next)
    control.entered(Checkpoint.Seq(2), late)
    assertEquals(control.lastBeat, Some(Engine.Control.Beat(Checkpoint.Seq.first, next)))
    control.stop()
    assert(control.continuing.isLeft)
    control.beat(late)
    control.entered(Checkpoint.Seq(2), late)
    assertEquals(control.lastBeat, Some(Engine.Control.Beat(Checkpoint.Seq.first, next)))
    control.request(RunSteps.Halt.Cancel, None)
    control.stop()
    assertEquals(control.halt, Some(RunSteps.Halt.Cancel))

  test("the worker owns queued -> running -> done, and a completed run cannot execute again"):
    val clock = Clock.fixed(Instant.parse("2026-12-20T12:00:00Z"), ZoneOffset.UTC)
    val memory = SharedMemory()
    val leases = LeaseService.InMemory(memory.cell(Map.empty), clock)
    val lease = value(leases.takeOver(Lease.Name.agents, Lease.Owner("holder:1"), Lease.Ttl(300L)))
    val runs =
      RunService.InMemory(
        RunJobs.InMemory(memory.cell(Map.empty)),
        leases,
        clock,
        IdSource.counting(clock.instant()),
        documents
      )
    val journal = StepJournal.InMemory(memory.cell(Vector.empty), runs, failures = failureDocuments, leases = leases)
    val calls = memory.cell(0)
    val workflows = new Engine.Workflows:
      def pipelines: Set[RunJobs.Pipeline] = Set(RunJobs.Pipeline("scripted"))
      def run(record: RunService.Record, steps: RunSteps): Either[RunSteps.Halt, Unit] =
        val _ = calls.updateAndGet(_ + 1)
        runs
          .observed(lease, record.row.id)(_.modify(_.progress).setTo(Some(RunJobs.Progress("completed"))))
          .left
          .map(RunSteps.Halt.Fail(_))
          .map(_ => ())
    val engine = Engine(runs, journal, leases, workflows, clock, memory, errors, supervision)
    val request = RunService.Request(
      RunJobs.Pipeline("scripted"),
      RunJobs.Target("fixture"),
      RunJobs.Document("{}"),
      RunJobs.Dry.Yes
    )
    val queued = value(engine.start(lease, request))
    assertEquals(engine.pending, Right(Vector(queued)))
    val done = value(engine.execute(lease, queued.row.id))
    assertEquals(done.state, RunState.Done)
    assertEquals(done.row.observed.progress, Some(RunJobs.Progress("completed")))
    assertEquals(engine.pending, Right(Vector.empty))
    assert(engine.execute(lease, queued.row.id).isLeft)
    assertEquals(calls.get(), 1)
    assert(engine.start(lease, request.modify(_.pipeline).setTo(RunJobs.Pipeline("unknown"))).isLeft)
    val unimplemented = value(runs.start(lease, request.modify(_.pipeline).setTo(RunJobs.Pipeline("unknown"))))
    assertEquals(engine.pending, Right(Vector.empty))
    assert(engine.execute(lease, unimplemented.row.id).isLeft)
    assertEquals(value(runs.found(unimplemented.row.id)).state, RunState.Queued)

  test("a propagated provider interruption pauses the durable run before owned work exits"):
    val clock = Clock.fixed(Instant.parse("2026-12-20T12:00:00Z"), ZoneOffset.UTC)
    val memory = SharedMemory()
    val leases = LeaseService.InMemory(memory.cell(Map.empty), clock)
    val lease = value(leases.takeOver(Lease.Name.agents, Lease.Owner("holder:1"), Lease.Ttl(300L)))
    val runs =
      RunService.InMemory(
        RunJobs.InMemory(memory.cell(Map.empty)),
        leases,
        clock,
        IdSource.counting(clock.instant()),
        documents
      )
    val journal = StepJournal.InMemory(memory.cell(Vector.empty), runs, failures = failureDocuments, leases = leases)
    val workflows = new Engine.Workflows:
      def pipelines: Set[RunJobs.Pipeline] = Set(RunJobs.Pipeline("scripted"))
      def run(record: RunService.Record, steps: RunSteps): Either[RunSteps.Halt, Unit] =
        throw InterruptedException("scripted provider interruption")
    val engine = Engine(runs, journal, leases, workflows, clock, memory, errors, supervision)
    val queued = value(
      engine.start(
        lease,
        RunService.Request(
          RunJobs.Pipeline("scripted"),
          RunJobs.Target("fixture"),
          RunJobs.Document("{}"),
          RunJobs.Dry.Yes
        )
      )
    )
    assertEquals(value(engine.execute(lease, queued.row.id)).state, RunState.Paused)
    assertEquals(value(runs.found(queued.row.id)).state, RunState.Paused)
    assertEquals(journal.attempts(queued.row.id), Right(Vector.empty))
