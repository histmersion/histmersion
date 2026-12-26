package com.histmersion
package domain.automation.agents

import domain.kernel.creator.Creator
import domain.kernel.entity.{Id, IdSource}
import domain.kernel.problem.{Outcome, Problem, Problems}
import util.database.{SharedMemory, SharedState}
import util.jobs.RunJobs
import util.nonempty.NonEmptyVector
import util.runtime.Live

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.time.{Clock, Duration, Instant, ZoneOffset}

import scala.caps.SharedCapability

final class EngineResumeSuite extends FunSuite:
  import EngineResumeSuite.*

  private given Creator = Creator.unrecorded

  private def ok[A](found: Either[Problems, A]): A = found.fold(problems => fail(problems.toString), identity)

  test("M7: the due query selects every waiting run and the paused runs whose resume time has come, oldest first"):
    val world = World()
    val waiting = world.parked(RunState.Waiting, None)
    val due = world.parked(RunState.Paused, Some(world.before))
    val _ = world.parked(RunState.Paused, Some(world.after))
    val _ = world.parked(RunState.Paused, None)
    val _ = world.parked(RunState.Done, None)
    val found = ok(world.runs.due(Set(RunJobs.Pipeline("scripted")), world.now))
    assertEquals(found.records.map(_.row.id), Vector(waiting, due))
    assertEquals(found.unreadable, Vector.empty)
    assertEquals(ok(world.runs.due(Set(RunJobs.Pipeline("other")), world.now)).records, Vector.empty)

  test("M7: the counts query counts runs per state, zero for a state with none"):
    val world = World()
    val _ = world.parked(RunState.Waiting, None)
    val _ = world.parked(RunState.Paused, Some(world.before))
    val _ = world.parked(RunState.Paused, None)
    assertEquals(
      ok(world.runs.counted(Set(RunState.Paused, RunState.Waiting, RunState.Running))),
      Map(
        RunState.Paused -> RunJobs.Count(2L),
        RunState.Waiting -> RunJobs.Count(1L),
        RunState.Running -> RunJobs.Count.none
      )
    )

  test("M2: while a drain is recorded no paused or waiting run is re-queued; once lifted the due one is"):
    val world = World()
    val due = world.parked(RunState.Paused, Some(world.before))
    world.draining.set(Engine.Drain.Standing.Draining)
    assertEquals(ok(world.engine.resumed(world.lease)), Engine.Resumed.none)
    assertEquals(ok(world.runs.found(due)).state, RunState.Paused)
    world.draining.set(Engine.Drain.Standing.Working)
    assertEquals(ok(world.engine.resumed(world.lease)).requeued, Vector(due))
    assertEquals(ok(world.runs.found(due)).state, RunState.Queued)

  test("H2: an unreadable row is refused with its problem while the readable due runs are still re-queued"):
    val world = World(unreadable = true)
    val due = world.parked(RunState.Paused, Some(world.before))
    val resumed = ok(world.engine.resumed(world.lease))
    assertEquals(resumed.requeued, Vector(due))
    assertEquals(resumed.refused, Vector(NonEmptyVector.one(BrokenRow)))
    assertEquals(world.engine.resumeDue(world.lease), Left(NonEmptyVector.one(BrokenRow)))

  test("H2: reconciliation pauses the readable running runs and reports an unreadable one instead of failing"):
    val world = World(unreadable = true)
    val running = world.parked(RunState.Running, None)
    assertEquals(ok(world.engine.reconciled(world.lease)), Vector(NonEmptyVector.one(BrokenRow)))
    assertEquals(ok(world.runs.found(running)).state, RunState.Paused)

object EngineResumeSuite:
  private def clock: Clock = Clock.fixed(Instant.parse("2026-12-20T12:00:00Z"), ZoneOffset.UTC)

  case object BrokenRow extends Problem:
    def outcome: Outcome = Outcome.Fault

  final class World(unreadable: Boolean = false)(using Creator) extends SharedCapability:
    val now: RunJobs.Stamp = RunJobs.Stamp.now(clock)
    val before: RunJobs.Stamp = RunJobs.Stamp.after(now, Duration.ofMinutes(-5))
    val after: RunJobs.Stamp = RunJobs.Stamp.after(now, Duration.ofMinutes(5))
    private val memory = SharedMemory()
    val leases: LeaseService = LeaseService.InMemory(memory.cell(Map.empty), clock)
    val lease: Lease = leases
      .takeOver(Lease.Name.agents, Lease.Owner("holder:1"), Lease.Ttl(300L))
      .fold(problems => throw Problem.Raised(problems), identity)
    private val stored = RunJobs.InMemory(memory.cell(Map.empty))
    private val jobs: RunJobs = if unreadable then Unreadable(stored) else stored
    val runs: RunService = RunService.InMemory(jobs, leases, clock, IdSource.counting(clock.instant()), documents)
    val draining: SharedState[Engine.Drain.Standing] = memory.cell(Engine.Drain.Standing.Working)
    private val drain = new Engine.Drain:
      def standing: Either[Problems, Engine.Drain.Standing] = Right(draining.get())
    private val journal =
      StepJournal.InMemory(memory.cell(Vector.empty), runs, failures = failureDocuments, leases = leases)
    private val workflows = new Engine.Workflows:
      def pipelines: Set[RunJobs.Pipeline] = Set(RunJobs.Pipeline("scripted"))
      def run(record: RunService.Record, steps: RunSteps): Either[RunSteps.Halt, Unit] = Right(())
    val engine: Engine =
      Engine(runs, journal, leases, workflows, clock, memory, errors, supervision, drain = drain)

    def parked(state: RunState, resumeAt: Option[RunJobs.Stamp]): Id[RunJobs.Row] =
      val queued = runs
        .start(
          lease,
          RunService.Request(RunJobs.Pipeline("scripted"), RunJobs.Target("t"), RunJobs.Document("{}"), RunJobs.Dry.No)
        )
        .fold(problems => throw Problem.Raised(problems), identity)
      val id = queued.row.id
      val running = moved(id, from = RunState.Queued, to = RunState.Running, resumeAt = None)
      if state != RunState.Running then
        val _ = moved(id, from = running.state, to = state, resumeAt = resumeAt)
      id

    private def moved(
        id: Id[RunJobs.Row],
        from: RunState,
        to: RunState,
        resumeAt: Option[RunJobs.Stamp]
    ): RunService.Record =
      runs
        .moved(
          lease,
          id,
          expected = from,
          to = to,
          RunService.Change(
            specification = None,
            observed = Some(RunJobs.Observed.empty.modify(_.resumeAt).setTo(resumeAt))
          )
        )
        .fold(problems => throw Problem.Raised(problems), identity)

  final private class Unreadable(stored: RunJobs) extends RunJobs:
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
      stored.due(asked).map(found => RunJobs.Found(found.rows, found.unreadable :+ NonEmptyVector.one(BrokenRow)))
    def every(status: RunJobs.Status): Either[Problems, RunJobs.Found] =
      stored.every(status).map(found => RunJobs.Found(found.rows, found.unreadable :+ NonEmptyVector.one(BrokenRow)))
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
