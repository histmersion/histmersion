package com.histmersion
package domain.automation.agents

import domain.kernel.problem.{Outcome, Problem, Problems}
import util.database.SharedMemory
import util.nonempty.NonEmptyVector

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
      private val held = memory.cell[Lease.Keeper.Holding](Lease.Keeper.Holding.Idle)
      def holding: Lease.Keeper.Holding = held.get()
      def stop(asked: Lease.Keeper.Grace): Either[Problems, Unit] =
        assertEquals(asked, grace)
        held.set(Lease.Keeper.Holding.Idle)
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
        held.set(Lease.Keeper.Holding.Held)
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

  test("H2: work that went idle under a renewed lease is re-adopted: stopped, reconciled and resumed"):
    val clock = Clock.fixed(Instant.parse("2026-12-20T12:00:00Z"), ZoneOffset.UTC)
    val memory = SharedMemory()
    val leases = LeaseService.InMemory(memory.cell(Map.empty), clock)
    val events = memory.cell(Vector.empty[LeaseKeeperSuite.Event])
    val held = memory.cell[Lease.Keeper.Holding](Lease.Keeper.Holding.Idle)
    val work = new Lease.Keeper.Owned:
      def holding: Lease.Keeper.Holding = held.get()
      def stop(grace: Lease.Keeper.Grace): Either[Problems, Unit] =
        held.set(Lease.Keeper.Holding.Idle)
        val _ = events.updateAndGet(_ :+ LeaseKeeperSuite.Event.Stopped)
        Right(())
      def reconcile(lease: Lease): Either[Problems, Unit] =
        val _ = events.updateAndGet(_ :+ LeaseKeeperSuite.Event.Reconciled)
        Right(())
      def resume(lease: Lease): Either[Problems, Unit] =
        held.set(Lease.Keeper.Holding.Held)
        val _ = events.updateAndGet(_ :+ LeaseKeeperSuite.Event.Resumed)
        Right(())
    val keeper = Lease.Keeper(
      leases,
      Lease.Owner("a:1"),
      Lease.Ttl(30L),
      Lease.Keeper.Grace.of(Duration.ofSeconds(1)),
      work,
      memory.cell(None)
    )
    assertEquals(keeper.poll(), Right(Lease.Change.Gained))
    held.set(Lease.Keeper.Holding.Idle)
    assertEquals(keeper.poll(), Right(Lease.Change.Recovered))
    assertEquals(held.get(), Lease.Keeper.Holding.Held)
    assertEquals(keeper.poll(), Right(Lease.Change.Kept))
    assertEquals(
      events.get(),
      Vector(
        LeaseKeeperSuite.Event.Reconciled,
        LeaseKeeperSuite.Event.Resumed,
        LeaseKeeperSuite.Event.Stopped,
        LeaseKeeperSuite.Event.Reconciled,
        LeaseKeeperSuite.Event.Resumed
      )
    )

  test("H2: work that cannot be stopped hands its lease back instead of renewing it"):
    val clock = Clock.fixed(Instant.parse("2026-12-20T12:00:00Z"), ZoneOffset.UTC)
    val memory = SharedMemory()
    val leases = LeaseService.InMemory(memory.cell(Map.empty), clock)
    val held = memory.cell[Lease.Keeper.Holding](Lease.Keeper.Holding.Idle)
    val stuck = NonEmptyVector.one(LeaseKeeperSuite.Stuck)
    val work = new Lease.Keeper.Owned:
      def holding: Lease.Keeper.Holding = held.get()
      def stop(grace: Lease.Keeper.Grace): Either[Problems, Unit] =
        held.set(Lease.Keeper.Holding.Idle)
        Left(stuck)
      def reconcile(lease: Lease): Either[Problems, Unit] = Right(())
      def resume(lease: Lease): Either[Problems, Unit] =
        held.set(Lease.Keeper.Holding.Held)
        Right(())
    val keeper = Lease.Keeper(
      leases,
      Lease.Owner("a:1"),
      Lease.Ttl(30L),
      Lease.Keeper.Grace.of(Duration.ofSeconds(1)),
      work,
      memory.cell(None)
    )
    assertEquals(keeper.poll(), Right(Lease.Change.Gained))
    val tenure = leases.holder(Lease.Name.agents).toOption.flatten.getOrElse(fail("no lease"))
    held.set(Lease.Keeper.Holding.Idle)
    assertEquals(keeper.poll(), Left(stuck))
    assert(leases.fenced(tenure)(Right(())).isLeft, "a worker that cannot stop must not keep its tenure")
    assertEquals(
      leases.claim(Lease.Name.agents, Lease.Owner("b:2"), Lease.Ttl(30L)).map {
        case Lease.Standing.Taken(_)                                 => "taken"
        case Lease.Standing.Renewed(_) | Lease.Standing.Elsewhere(_) => "refused"
      },
      Right("taken")
    )

  test("a claim that throws (a deadlock) stops the work and answers a problem; the next poll takes the lease again"):
    val clock = Clock.fixed(Instant.parse("2026-12-20T12:00:00Z"), ZoneOffset.UTC)
    val memory = SharedMemory()
    val stored = LeaseService.InMemory(memory.cell(Map.empty), clock)
    val failing = AtomicReference(false)
    val leases = new LeaseService:
      def claim(name: Lease.Name, owner: Lease.Owner, ttl: Lease.Ttl): Either[Problems, Lease.Standing] =
        if failing.getAndSet(false) then throw IllegalStateException("deadlock detected")
        else stored.claim(name, owner, ttl)
      def takeOver(name: Lease.Name, owner: Lease.Owner, ttl: Lease.Ttl): Either[Problems, Lease] =
        stored.takeOver(name, owner, ttl)
      def holder(name: Lease.Name): Either[Problems, Option[Lease]] = stored.holder(name)
      def release(lease: Lease): Either[Problems, Boolean] = stored.release(lease)
      def fenced[A](lease: Lease)(publish: => Either[Problems, A]): Either[Problems, A] = stored.fenced(lease)(publish)
    val events = memory.cell(Vector.empty[LeaseKeeperSuite.Event])
    val held = memory.cell[Lease.Keeper.Holding](Lease.Keeper.Holding.Idle)
    val work = new Lease.Keeper.Owned:
      def holding: Lease.Keeper.Holding = held.get()
      def stop(grace: Lease.Keeper.Grace): Either[Problems, Unit] =
        held.set(Lease.Keeper.Holding.Idle)
        val _ = events.updateAndGet(_ :+ LeaseKeeperSuite.Event.Stopped)
        Right(())
      def reconcile(lease: Lease): Either[Problems, Unit] =
        val _ = events.updateAndGet(_ :+ LeaseKeeperSuite.Event.Reconciled)
        Right(())
      def resume(lease: Lease): Either[Problems, Unit] =
        held.set(Lease.Keeper.Holding.Held)
        val _ = events.updateAndGet(_ :+ LeaseKeeperSuite.Event.Resumed)
        Right(())
    val keeper = Lease.Keeper(
      leases,
      Lease.Owner("a:1"),
      Lease.Ttl(30L),
      Lease.Keeper.Grace.of(Duration.ofSeconds(1)),
      work,
      memory.cell(None)
    )
    assertEquals(keeper.poll(), Right(Lease.Change.Gained))
    failing.set(true)
    assertEquals(
      keeper.poll(),
      Left(
        NonEmptyVector.one(
          RunSupervisor.Refused.Faulted(RunSupervisor.Fault.of(IllegalStateException("deadlock detected")))
        )
      )
    )
    assertEquals(held.get(), Lease.Keeper.Holding.Idle)
    assertEquals(keeper.poll(), Right(Lease.Change.Gained))
    assertEquals(held.get(), Lease.Keeper.Holding.Held)
    assertEquals(
      events.get(),
      Vector(
        LeaseKeeperSuite.Event.Reconciled,
        LeaseKeeperSuite.Event.Resumed,
        LeaseKeeperSuite.Event.Stopped,
        LeaseKeeperSuite.Event.Reconciled,
        LeaseKeeperSuite.Event.Resumed
      )
    )

object LeaseKeeperSuite:
  enum Event derives CanEqual:
    case Stopped, Reconciled, Resumed

  case object Stuck extends Problem:
    def outcome: Outcome = Outcome.Fault
