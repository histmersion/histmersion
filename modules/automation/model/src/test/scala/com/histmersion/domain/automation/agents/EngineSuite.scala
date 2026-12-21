package com.histmersion
package domain.automation.agents

import domain.kernel.creator.Creator
import domain.kernel.entity.IdSource
import domain.kernel.problem.Problems
import util.database.SharedMemory
import util.jobs.RunJobs

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}

final class EngineSuite extends FunSuite:
  private given Creator = Creator.unrecorded
  private def value[A](result: Either[Problems, A]): A = result.fold(p => fail(p.toString), identity)

  test("the worker owns queued -> running -> done, and a completed run cannot execute again"):
    val clock = Clock.fixed(Instant.parse("2026-12-20T12:00:00Z"), ZoneOffset.UTC)
    val memory = SharedMemory()
    val leases = LeaseService.InMemory(memory.cell(Map.empty), clock)
    val lease = value(leases.takeOver(Lease.Name.agents, Lease.Owner("holder:1"), Lease.Ttl(300L)))
    val runs =
      RunService.InMemory(RunJobs.InMemory(memory.cell(Map.empty)), leases, clock, IdSource.counting(clock.instant()))
    val journal = StepJournal.InMemory(memory.cell(Vector.empty), runs)
    val calls = memory.cell(0)
    val workflows = new Engine.Workflows:
      def pipelines: Set[RunJobs.Pipeline] = Set(RunJobs.Pipeline("scripted"))
      def run(record: RunService.Record, steps: RunSteps): Either[RunSteps.Halt, Unit] =
        val _ = calls.updateAndGet(_ + 1)
        Right(())
    val engine = Engine(runs, journal, leases, workflows, clock, memory)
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
      RunService.InMemory(RunJobs.InMemory(memory.cell(Map.empty)), leases, clock, IdSource.counting(clock.instant()))
    val journal = StepJournal.InMemory(memory.cell(Vector.empty), runs)
    val workflows = new Engine.Workflows:
      def pipelines: Set[RunJobs.Pipeline] = Set(RunJobs.Pipeline("scripted"))
      def run(record: RunService.Record, steps: RunSteps): Either[RunSteps.Halt, Unit] =
        throw InterruptedException("scripted provider interruption")
    val engine = Engine(runs, journal, leases, workflows, clock, memory)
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
