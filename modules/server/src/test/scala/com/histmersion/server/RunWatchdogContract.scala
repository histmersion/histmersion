package com.histmersion
package server

import domain.automation.agents.{DurableWorker, Lease, RunState, RunToken}
import domain.kernel.creator.Creator
import domain.kernel.problem.Problems
import kernel.boundary.text.Show.shown
import util.jobs.RunJobs
import util.runtime.Scope

import hearth.kindlings.optics.syntax.*

import java.time.Duration

abstract class RunWatchdogContract extends RunGenerationContract:
  private given Creator = Creator.unrecorded
  private def value[A](result: Either[Problems, A]): A = result.fold(problems => fail(problems.toString), identity)

  test("the watchdog stops each process tree, fences late results, resumes once and fails the maximum stall"):
    withJournal { (runs, leases, journal, clock) =>
      val lease = value(leases.takeOver(Lease.Name.agents, Lease.Owner("watchdog:1"), Lease.Ttl(1000L)))
      val context = RunWatchdogFixture(runs, leases, journal, clock, lease)
      val queued = value(context.engine.start(lease, RunSupervisorFixture.request(RunJobs.Target("blocked"))))
      Scope.supervised {
        val worker = DurableWorker(
          context.engine,
          summon[Scope],
          context.held,
          context.revocation,
          context.reporter,
          context.grace
        )
        worker.tick()
        assert(context.processes(0).began())
        assert(context.tokens.admitted(context.offered.get().head, RunToken.Path.Shared).isRight)
        clock.advance(61L)
        worker.tick()
        assert(context.processes(0).dead())
        val first = value(runs.found(queued.row.id))
        assertEquals(first.state, RunState.Paused)
        assertEquals(first.row.observed.warnings.size, 1)
        assertEquals(
          first.row.observed.resumeAt,
          Some(RunJobs.Stamp.after(RunJobs.Stamp.now(clock), Duration.ofMinutes(2)))
        )
        val error = first.row.observed.error.getOrElse(fail("the stall had no durable error"))
        val entry = DataOracle.json(error.shown).asArray.getOrElse(fail("no stored entry")).head
        assertEquals(DataOracle.text(entry, "case"), "Halted")
        assertEquals(DataOracle.text(DataOracle.field(entry, "data"), "cause"), "Stalled")
        assert(context.tokens.admitted(context.offered.get().head, RunToken.Path.Shared).isLeft)
        assertEquals(journal.attempts(queued.row.id), Right(Vector.empty))
        worker.tick()
        assertEquals(context.calls, 1)
        clock.advance(121L)
        worker.tick()
        assert(context.processes(1).began())
        assertEquals(value(runs.found(queued.row.id)).state, RunState.Running)
        clock.advance(61L)
        worker.tick()
        assert(context.processes(1).dead())
        val failed = value(runs.found(queued.row.id))
        assertEquals(failed.state, RunState.Failed)
        assertEquals(failed.row.observed.resumeAt, None)
        assertEquals(failed.row.observed.warnings.size, 2)
        assertEquals(context.calls, 2)
        assertEquals(context.revoked.get(), Vector(queued.row.id, queued.row.id))
        val stopped = DataOracle
          .json(failed.row.observed.error.getOrElse(fail("the failed stall had no error")).shown)
          .asArray
          .getOrElse(fail("no failed entry"))
          .head
        assertEquals(DataOracle.text(stopped, "case"), "Stopped")
        val data = DataOracle.field(DataOracle.field(DataOracle.field(stopped, "data"), "stop"), "Stalled")
        assertEquals(DataOracle.field(data, "times").asNumber.flatMap(_.toInt), Some(2))
        assertEquals(journal.attempts(queued.row.id), Right(Vector.empty))
        worker.tick()
        assertEquals(context.calls, 2)
        value(worker.stop(context.grace.current))
        assertEquals(context.reported.get(), Vector.empty)
      }
    }

  test("only observed activity advances heartbeat, and a stopped step's late activity cannot revive it"):
    withJournal { (runs, leases, journal, clock) =>
      val lease = value(leases.takeOver(Lease.Name.agents, Lease.Owner("watchdog:1"), Lease.Ttl(1000L)))
      val context = RunWatchdogFixture(runs, leases, journal, clock, lease)
      val queued = value(context.engine.start(lease, RunSupervisorFixture.request(RunJobs.Target("blocked"))))
      Scope.supervised {
        val worker = DurableWorker(
          context.engine,
          summon[Scope],
          context.held,
          context.revocation,
          context.reporter,
          context.grace
        )
        worker.tick()
        assert(context.processes(0).began())
        clock.advance(40L)
        context.signOfLife()
        val observed = RunJobs.Stamp.now(clock)
        worker.tick()
        assertEquals(value(runs.found(queued.row.id)).row.observed.heartbeat, Some(observed))
        clock.advance(30L)
        worker.tick()
        assertEquals(value(runs.found(queued.row.id)).state, RunState.Running)
        assertEquals(value(runs.found(queued.row.id)).row.observed.heartbeat, Some(observed))
        clock.advance(31L)
        worker.tick()
        assert(context.processes(0).dead())
        assertEquals(value(runs.found(queued.row.id)).state, RunState.Paused)
        value(worker.stop(context.grace.current))
        clock.advance(1L)
        context.signOfLife()
        worker.tick()
        assertEquals(value(runs.found(queued.row.id)).row.observed.heartbeat, Some(observed))
        assertEquals(context.reported.get(), Vector.empty)
      }
    }

  test("a reloaded stall threshold applies to an executing run"):
    withJournal { (runs, leases, journal, clock) =>
      val lease = value(leases.takeOver(Lease.Name.agents, Lease.Owner("watchdog:1"), Lease.Ttl(1000L)))
      val context = RunWatchdogFixture(runs, leases, journal, clock, lease)
      val queued = value(context.engine.start(lease, RunSupervisorFixture.request(RunJobs.Target("blocked"))))
      Scope.supervised {
        val worker = DurableWorker(
          context.engine,
          summon[Scope],
          context.held,
          context.revocation,
          context.reporter,
          context.grace
        )
        worker.tick()
        assert(context.processes(0).began())
        clock.advance(40L)
        worker.tick()
        assertEquals(value(runs.found(queued.row.id)).state, RunState.Running)
        context.policy.set(context.policy.get().modify(_.stall).setTo(Duration.ofSeconds(30)))
        worker.tick()
        assert(context.processes(0).dead())
        assertEquals(value(runs.found(queued.row.id)).state, RunState.Paused)
        value(worker.stop(context.grace.current))
        assertEquals(context.reported.get(), Vector.empty)
      }
    }

  test("restart schedules only recognized unattended origins; a person's or unknown run remains paused"):
    withJournal { (runs, leases, journal, clock) =>
      val lease = value(leases.takeOver(Lease.Name.agents, Lease.Owner("watchdog:1"), Lease.Ttl(1000L)))
      val context = RunWatchdogFixture(runs, leases, journal, clock, lease)
      val expected = Vector(
        None -> RunState.Paused,
        Some(RunJobs.Origin("person")) -> RunState.Paused,
        Some(RunJobs.Origin("scheduler")) -> RunState.Queued,
        Some(RunJobs.Origin("run")) -> RunState.Queued,
        Some(RunJobs.Origin("ingest")) -> RunState.Queued,
        Some(RunJobs.Origin("manager")) -> RunState.Queued,
        Some(RunJobs.Origin("unknown")) -> RunState.Paused
      )
      val created = expected.map { (origin, _) =>
        val request =
          RunSupervisorFixture.request(RunJobs.Target("recovered")).modify(_.specification.origin).setTo(origin)
        val queued = value(context.engine.start(lease, request))
        value(runs.transition(lease, queued.row.id, expected = RunState.Queued, to = RunState.Running))
      }
      value(context.engine.reconcile(lease))
      created.foreach { record =>
        val paused = value(runs.found(record.row.id))
        assertEquals(paused.state, RunState.Paused)
        val entry = DataOracle
          .json(paused.row.observed.error.getOrElse(fail("no restart error")).shown)
          .asArray
          .getOrElse(fail("no restart entry"))
          .head
        assertEquals(DataOracle.text(entry, "case"), "Interrupted")
      }
      value(context.engine.resumeDue(lease))
      assertEquals(
        created.map(record => value(runs.found(record.row.id)).state),
        Vector.fill(created.size)(RunState.Paused)
      )
      clock.advance(61L)
      value(context.engine.resumeDue(lease))
      assertEquals(created.map(record => value(runs.found(record.row.id)).state), expected.map(_._2))
      assertEquals(context.calls, 0)
    }
