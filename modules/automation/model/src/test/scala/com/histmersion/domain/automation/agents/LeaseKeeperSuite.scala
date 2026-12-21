package com.histmersion
package domain.automation.agents

import domain.kernel.problem.Problems
import util.database.SharedMemory

import munit.FunSuite

import java.time.{Clock, Duration, Instant, ZoneId, ZoneOffset}
import java.util.concurrent.atomic.AtomicReference

final class LeaseKeeperSuite extends FunSuite:
  test("Q3: two holders stop lost work within the grace and reconcile every new tenure before resuming"):
    val now = AtomicReference(Instant.parse("2026-12-20T12:00:00Z"))
    val clock = new Clock:
      def getZone: ZoneId = ZoneOffset.UTC
      override def withZone(zone: ZoneId): Clock = this
      def instant(): Instant = now.get()
    val memory = SharedMemory()
    val leases = LeaseService.InMemory(memory.cell(Map.empty), clock)
    val events = memory.cell(Vector.empty[(Lease.Owner, LeaseKeeperSuite.Event)])
    val grace = Lease.Keeper.Grace.of(Duration.ofSeconds(2))
    final class Work(owner: Lease.Owner) extends Lease.Keeper.Owned:
      def stop(asked: Lease.Keeper.Grace): Either[Problems, Unit] =
        assertEquals(asked, grace)
        val _ = now.updateAndGet(_.plusSeconds(2))
        val _ = events.updateAndGet(_ :+ (owner -> LeaseKeeperSuite.Event.Stopped))
        Right(())
      def reconcile(lease: Lease): Either[Problems, Unit] =
        assert(leases.fenced(lease)(Right(())).isRight)
        val _ = events.updateAndGet(_ :+ (owner -> LeaseKeeperSuite.Event.Reconciled))
        Right(())
      def resume(lease: Lease): Either[Problems, Unit] =
        assertEquals(events.get().lastOption, Some(owner -> LeaseKeeperSuite.Event.Reconciled))
        assert(leases.fenced(lease)(Right(())).isRight)
        val _ = events.updateAndGet(_ :+ (owner -> LeaseKeeperSuite.Event.Resumed))
        Right(())
    val a = Lease.Owner("a:1")
    val b = Lease.Owner("b:2")
    val first = Lease.Keeper(leases, a, Lease.Ttl(30L), grace, Work(a), memory.cell(None))
    val second = Lease.Keeper(leases, b, Lease.Ttl(30L), grace, Work(b), memory.cell(None))
    assertEquals(first.poll(), Right(Lease.Change.Gained))
    assertEquals(second.poll(), Right(Lease.Change.Waiting))
    assertEquals(first.poll(), Right(Lease.Change.Kept))
    val _ = now.updateAndGet(_.plusSeconds(31))
    assertEquals(second.poll(), Right(Lease.Change.Gained))
    val lostAt = now.get()
    assertEquals(first.poll(), Right(Lease.Change.Lost))
    assertEquals(Duration.between(lostAt, now.get()), Duration.ofSeconds(2))
    assertEquals(first.poll(), Right(Lease.Change.Waiting))
    assert(second.restored().isRight)
    assertEquals(second.close(), Right(()))
    assertEquals(
      events.get(),
      Vector(
        a -> LeaseKeeperSuite.Event.Reconciled,
        a -> LeaseKeeperSuite.Event.Resumed,
        b -> LeaseKeeperSuite.Event.Reconciled,
        b -> LeaseKeeperSuite.Event.Resumed,
        a -> LeaseKeeperSuite.Event.Stopped,
        b -> LeaseKeeperSuite.Event.Stopped,
        b -> LeaseKeeperSuite.Event.Reconciled,
        b -> LeaseKeeperSuite.Event.Resumed,
        b -> LeaseKeeperSuite.Event.Stopped
      )
    )

object LeaseKeeperSuite:
  enum Event derives CanEqual:
    case Stopped, Reconciled, Resumed
