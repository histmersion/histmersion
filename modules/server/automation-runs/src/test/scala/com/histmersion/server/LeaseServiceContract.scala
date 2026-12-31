package com.histmersion
package server

import domain.automation.agents.{Lease, LeaseService}
import domain.kernel.problem.Problems
import util.nonempty.NonEmptyVector
import util.runtime.Scope

import munit.FunSuite

import java.time.{Clock, Instant, ZoneId, ZoneOffset}
import java.util.concurrent.atomic.AtomicReference

import scala.util.Random

abstract class LeaseServiceContract extends FunSuite:
  import LeaseServiceContract.*

  protected def withLeases[A](use: (LeaseService, Moving) => A): A

  protected def scheduleSteps: Int

  private def held(found: Either[Problems, Lease.Standing]): Lease = found match
    case Right(Lease.Standing.Renewed(lease))    => lease
    case Right(Lease.Standing.Taken(lease))      => lease
    case Right(Lease.Standing.Elsewhere(holder)) => fail(s"held elsewhere: ${holder.toString}")
    case Left(problems)                          => fail(problems.toString)

  private def change(found: Either[Problems, Lease.Standing]): Option[Lease.Change] =
    found.toOption.map(standing => Lease.Change.of(None, standing))

  private def published(leases: LeaseService, lease: Lease): Boolean =
    leases.fenced(lease)(Right(())) match
      case Right(())   => true
      case Left(found) =>
        assertEquals(found, NonEmptyVector.one(LeaseService.Refused.Fenced(lease)))
        false

  test("the first claim takes the lease's first tenure; renewing keeps its fence, another owner waits"):
    withLeases { (leases, clock) =>
      val first = leases.claim(Lease.Name.agents, A, Ttl)
      assertEquals(change(first), Some(Lease.Change.Gained))
      val taken = held(first)
      assertEquals(taken.fence, Lease.Fence(1L))
      clock.advance(10L)
      val renewed = leases.claim(Lease.Name.agents, A, Ttl)
      assertEquals(change(renewed), Some(Lease.Change.Kept))
      assertEquals(held(renewed).fence, Lease.Fence(1L))
      assert(held(renewed).until != taken.until)
      assertEquals(leases.claim(Lease.Name.agents, B, Ttl), Right(Lease.Standing.Elsewhere(held(renewed))))
      assertEquals(leases.holder(Lease.Name.agents), Right(Some(held(renewed))))
    }

  test("Q3: an expired lease is taken by the other holder; the old holder's writes are fenced and it sees the loss"):
    withLeases { (leases, clock) =>
      val old = held(leases.claim(Lease.Name.agents, A, Ttl))
      assert(published(leases, old))
      clock.advance(31L)
      assert(!published(leases, old), "an expired holder published")
      val taken = held(leases.claim(Lease.Name.agents, B, Ttl))
      assertEquals(taken.fence, Lease.Fence(2L))
      assert(!published(leases, old))
      assert(published(leases, taken))
      val again = leases.claim(Lease.Name.agents, A, Ttl)
      assertEquals(again.map(standing => Lease.Change.of(Some(old), standing)), Right(Lease.Change.Lost))
    }

  test("Q3: the same owner taking its expired lease again starts a new tenure; the old one stays fenced"):
    withLeases { (leases, clock) =>
      val old = held(leases.claim(Lease.Name.agents, A, Ttl))
      clock.advance(45L)
      val next = leases.claim(Lease.Name.agents, A, Ttl)
      assertEquals(change(next), Some(Lease.Change.Gained))
      assertEquals(held(next).fence, Lease.Fence(2L))
      assert(!published(leases, old))
      assert(published(leases, held(next)))
    }

  test("a released lease is free at once, and its holder publishes nothing more"):
    withLeases { (leases, clock) =>
      val old = held(leases.claim(Lease.Name.agents, A, Ttl))
      assertEquals(leases.release(old), Right(true))
      assertEquals(leases.release(old), Right(false))
      assert(!published(leases, old))
      clock.advance(1L)
      val taken = held(leases.claim(Lease.Name.agents, B, Ttl))
      assertEquals(taken.fence, Lease.Fence(2L))
      assert(published(leases, taken))
    }

  test("a restore takes the lease over: a new tenure that fences the holder before it"):
    withLeases { (leases, _) =>
      val old = held(leases.claim(Lease.Name.agents, B, Ttl))
      val restored = leases.takeOver(Lease.Name.agents, A, Ttl).fold(problems => fail(problems.toString), identity)
      assertEquals(restored.fence, Lease.Fence(2L))
      assert(!published(leases, old))
      assert(published(leases, restored))
    }

  test("law: of many owners claiming at once, exactly one takes the lease"):
    Vector(2, 4, 8, 16).foreach { owners =>
      withLeases { (leases, _) =>
        val standings = Scope.supervised {
          Vector
            .tabulate(owners)(index => Scope.fork(leases.claim(Lease.Name.agents, Many(index), Ttl)))
            .map(_.join())
        }
        assertEquals(standings.count(found => change(found).contains(Lease.Change.Gained)), 1, s"$owners owners")
      }
    }

  test("law Q3: under any schedule of two holders and a fake clock, at most one publishes, the newest tenure"):
    withLeases { (leases, clock) =>
      val random = Random(20261224L)
      val believedAtEnd = (1 to scheduleSteps).foldLeft(Map.empty[Lease.Owner, Lease]) { (believed, _) =>
        val owner = if random.nextBoolean() then A else B
        val next = random.nextInt(5) match
          case 0 =>
            clock.advance(random.nextInt(40).toLong)
            believed
          case 1 =>
            believed.get(owner).foreach(lease => leases.release(lease).fold(p => fail(p.toString), identity))
            believed - owner
          case _ =>
            leases.claim(Lease.Name.agents, owner, Ttl).fold(p => fail(p.toString), identity) match
              case Lease.Standing.Renewed(lease) => believed.updated(owner, lease)
              case Lease.Standing.Taken(lease)   => believed.updated(owner, lease)
              case Lease.Standing.Elsewhere(_)   => believed
        val publishing = next.values.toVector.filter(lease => published(leases, lease))
        assert(publishing.size <= 1, publishing.toString)
        publishing.foreach(lease =>
          assert(next.values.forall(other => Ordering[Lease.Fence].lteq(other.fence, lease.fence)))
        )
        next
      }
      assert(believedAtEnd.size <= 2)
    }

object LeaseServiceContract:
  def A: Lease.Owner = Lease.Owner("server-a:101")
  def B: Lease.Owner = Lease.Owner("server-b:202")
  def Ttl: Lease.Ttl = Lease.Ttl(30L)

  def Many: Vector[Lease.Owner] = Vector(
    Lease.Owner("s0:1"),
    Lease.Owner("s1:1"),
    Lease.Owner("s2:1"),
    Lease.Owner("s3:1"),
    Lease.Owner("s4:1"),
    Lease.Owner("s5:1"),
    Lease.Owner("s6:1"),
    Lease.Owner("s7:1"),
    Lease.Owner("s8:1"),
    Lease.Owner("s9:1"),
    Lease.Owner("s10:1"),
    Lease.Owner("s11:1"),
    Lease.Owner("s12:1"),
    Lease.Owner("s13:1"),
    Lease.Owner("s14:1"),
    Lease.Owner("s15:1")
  )

  final class Moving(start: Instant) extends Clock:
    private val now = AtomicReference(start)
    def advance(seconds: Long): Unit =
      val _ = now.updateAndGet(_.plusSeconds(seconds))
    def getZone: ZoneId = ZoneOffset.UTC
    override def withZone(zone: ZoneId): Clock = this
    override def instant: Instant = now.get()

  def moving: Moving = Moving(Instant.parse("2026-12-20T10:00:00Z"))
