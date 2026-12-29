package com.histmersion
package server

import domain.automation.agents.{Lease, LeaseService, PostgresLeaseRepository}
import domain.kernel.problem.Problems
import util.database.{Instance, TestDatabase}
import util.runtime.Scope

import java.util.concurrent.{CountDownLatch, TimeUnit}
import java.util.concurrent.atomic.AtomicReference

import scala.concurrent.duration.Duration

final class PostgresLeaseSuite extends LeaseServiceContract:
  import LeaseServiceContract.*

  override def munitTimeout: Duration = Duration(5, "min")

  protected def scheduleSteps: Int = 300

  protected def withLeases[A](use: (LeaseService, LeaseServiceContract.Moving) => A): A =
    TestDatabase.scratch("agent_leases") { settings =>
      TestDatabase.opened(settings, Instance.Holder("agent-leases")) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        val clock = LeaseServiceContract.moving
        use(LeaseService(database.transactor, database.transactor, PostgresLeaseRepository(), clock), clock)
      }
    }

  test("the holder renews while its own fenced work runs longer than the lease; a takeover waits for that work"):
    withLeases { (leases, clock) =>
      val lease = leases.claim(Lease.Name.agents, A, Ttl) match
        case Right(Lease.Standing.Taken(taken)) => taken
        case other                              => fail(other.toString)
      val working = CountDownLatch(1)
      val finish = CountDownLatch(1)
      val renewed = CountDownLatch(1)
      val takenOver = CountDownLatch(1)
      val takeover = AtomicReference(Option.empty[Either[Problems, Lease.Standing]])
      Scope.supervised {
        val work = Scope.fork(leases.fenced(lease) {
          working.countDown()
          val _ = finish.await(60, TimeUnit.SECONDS)
          Right(())
        })
        assert(working.await(30, TimeUnit.SECONDS), "the fenced work did not start")
        clock.advance(10L)
        val renewal = Scope.fork {
          val found = leases.claim(Lease.Name.agents, A, Ttl)
          renewed.countDown()
          found
        }
        assert(renewed.await(10, TimeUnit.SECONDS), "the holder's renewal waited for its own fenced work")
        renewal.join() match
          case Right(Lease.Standing.Renewed(kept)) => assertEquals(kept.fence, lease.fence)
          case found                               => fail(found.toString)
        clock.advance(31L)
        val other = Scope.fork {
          takeover.set(Some(leases.claim(Lease.Name.agents, B, Ttl)))
          takenOver.countDown()
        }
        assert(!takenOver.await(2, TimeUnit.SECONDS), "another owner took the lease while the holder's work ran")
        finish.countDown()
        assertEquals(work.join(), Right(()))
        other.join()
        assert(takenOver.await(10, TimeUnit.SECONDS))
        takeover.get() match
          case Some(Right(Lease.Standing.Taken(taken))) => assertEquals(taken.fence, Lease.Fence(2L))
          case found                                    => fail(found.toString)
      }
    }
