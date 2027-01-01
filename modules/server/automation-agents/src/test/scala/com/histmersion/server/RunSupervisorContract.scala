package com.histmersion
package server

import domain.automation.agents.{Lease, RunState, RunSupervisor}
import domain.kernel.creator.Creator
import domain.kernel.problem.Problems
import util.jobs.RunJobs
import util.runtime.Scope

import hearth.kindlings.optics.syntax.*

import java.time.Duration

abstract class RunSupervisorContract extends DurableWorkerContract:
  private given Creator = Creator.unrecorded
  private def value[A](result: Either[Problems, A]): A = result.fold(problems => fail(problems.toString), identity)

  test("Q3: maintenance stops processes before replacement, rotates the owner, and dispatches only the restored queue"):
    withJournal { (runs, leases, journal, clock) =>
      val context = RunSupervisorFixture(runs, leases, journal, clock)
      Scope.supervised {
        value(context.supervisor.start())
        val oldLease = context.supervisor.lease.getOrElse(fail("the supervisor did not acquire its lease"))
        val active = value(context.start(RunJobs.Target("before")))
        assert(context.process.began(), "the owned process did not start")
        val stale = value(context.start(RunJobs.Target("stale")))
        val restored = value(context.supervisor.quiesced {
          assertEquals(context.supervisor.lease, None)
          assert(context.process.dead())
          assertEquals(value(runs.found(active.row.id)).state, RunState.Paused)
          val replacement = value(leases.takeOver(Lease.Name.agents, Lease.Owner("restore:1"), Lease.Ttl(30L)))
          val _ = value(runs.transition(replacement, stale.row.id, expected = RunState.Queued, to = RunState.Cancelled))
          runs.start(replacement, RunSupervisorFixture.request(RunJobs.Target("replacement")))
        })
        val newLease = context.supervisor.lease.getOrElse(fail("the restored supervisor did not resume"))
        assert(newLease.owner != oldLease.owner)
        assert(newLease.owner != Lease.Owner("restore:1"))
        assert(leases.fenced(oldLease)(Right(())).isLeft)
        assert(context.replacement.await(Duration.ofSeconds(15)).isDefined)
        value(context.supervisor.close())
        assertEquals(context.calls.get(), Vector(RunJobs.Target("before"), RunJobs.Target("replacement")))
        assertEquals(value(runs.found(stale.row.id)).state, RunState.Cancelled)
        assertEquals(value(runs.found(restored.row.id)).row.target, RunJobs.Target("replacement"))
        assertEquals(journal.attempts(active.row.id), Right(Vector.empty))
        assertEquals(context.reported.get(), Vector.empty)
      }
    }

  test("agents disabled at startup takes no lease and dispatches no queued work"):
    withJournal { (runs, leases, journal, clock) =>
      val bootstrap = value(leases.takeOver(Lease.Name.agents, Lease.Owner("bootstrap:1"), Lease.Ttl(30L)))
      val queued = value(runs.start(bootstrap, RunSupervisorFixture.request(RunJobs.Target("before"))))
      val context = RunSupervisorFixture(runs, leases, journal, clock)
      context.policy.set(context.policy.get().modify(_.enabled).setTo(RunSupervisor.Enabled.Off))
      Scope.supervised {
        value(context.supervisor.start())
        assertEquals(context.supervisor.lease, None)
        value(context.supervisor.close())
      }
      assertEquals(leases.holder(Lease.Name.agents), Right(Some(bootstrap)))
      assertEquals(value(runs.found(queued.row.id)).state, RunState.Queued)
      assertEquals(context.calls.get(), Vector.empty)
    }

  test("an exceptional maintenance body resumes a fresh tenure before propagating its failure"):
    withJournal { (runs, leases, journal, clock) =>
      val context = RunSupervisorFixture(runs, leases, journal, clock)
      Scope.supervised {
        value(context.supervisor.start())
        val oldLease = context.supervisor.lease.getOrElse(fail("the supervisor did not acquire its lease"))
        val _ = intercept[IllegalStateException] {
          context.supervisor.quiesced[Unit](throw IllegalStateException("scripted restore failure"))
        }
        val next = context.supervisor.lease.getOrElse(fail("the failed maintenance body left the supervisor paused"))
        assert(next.owner != oldLease.owner)
        assert(leases.fenced(oldLease)(Right(())).isLeft)
        value(context.supervisor.close())
        assertEquals(context.reported.get(), Vector.empty)
      }
    }
