package com.histmersion
package domain.automation.managers

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

import java.time.Duration

final class ItemDecisionLawSuite extends FunSuite:
  import ItemDecisionLawSuite.*
  import Manager.Item.Status
  import Manager.Item.Status.Move

  private def holds(property: Prop): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(2_000), property)
    assert(result.passed, result.status.toString)

  test("the item table moves along master's edges only, and a settled item leaves only by a reopen to pending"):
    for
      from <- Status.values
      to <- Status.values
    do
      val proceeds = Status.moved(current = from, expected = from, to = to, move = Move.Proceed).isDefined
      val reopens = Status.moved(current = from, expected = from, to = to, move = Move.Reopen).isDefined
      assertEquals(proceeds, MasterEdges.contains(from -> to), (from, to))
      assertEquals(reopens, Status.settled(from) && to == Status.Pending, (from, to))

  test("law: a compare-and-set moves only from the expected status"):
    for
      current <- Status.values
      expected <- Status.values
      to <- Status.values
      move <- Move.values
    do
      val moved = Status.moved(current = current, expected = expected, to = to, move = move)
      assert(current == expected || moved.isEmpty, (current, expected, to, move))
      assert(moved.forall(_ == to))

  test("law: only a due pending item of an active manager with no hold is dispatched"):
    for
      status <- Status.values
      due <- Vector(true, false)
      active <- Vector(true, false)
      held <- Vector(true, false)
    do
      assertEquals(
        Status.dispatchable(status = status, due = due, managerActive = active, held = held),
        status == Status.Pending && due && active && !held,
        (status, due, active, held)
      )

  test("law: every status reads back from its wire word, and no other word reads"):
    Status.values.foreach(status => assertEquals(Status.read(status.wire), Some(status)))
    assertEquals(Status.read(Status.Wire("Pending")), None)
    assertEquals(Status.read(Status.Wire("waiting")), None)

  test("law: the backoff is at least the base, at most the cap, grows with failures and is master's formula"):
    holds(Prop.forAll(Gen.choose(1, 240), Gen.choose(1, 100_000), Gen.choose(-3, 60)) { (base, cap, failed) =>
      val rule = retries(base = base, cap = cap, maxFailures = 5)
      val now = rule.delay(Counted.failures(failed))
      val next = rule.delay(Counted.failures(failed + 1))
      val exponent = (failed - 1).max(0).min(30)
      val master = Duration.ofMinutes(cap.toLong.min(base.toLong * (1L << exponent)).max(1L))
      now.compareTo(master) == 0 && now.toMinutes <= cap.max(1) && (base > cap || now.toMinutes >= base) &&
      next.compareTo(now) >= 0
    })

  test("law: an item stops at max-failures, at least one, and never before"):
    holds(Prop.forAll(Gen.choose(-2, 20), Gen.choose(-2, 30)) { (maxFailures, failed) =>
      val rule = retries(base = 2, cap = 60, maxFailures = maxFailures)
      val counted = failed.max(0) + 1
      val expected =
        if counted >= maxFailures.max(1) then Manager.Retries.Next.Stop(Counted.failures(counted))
        else Manager.Retries.Next.Retry(Counted.failures(counted), rule.delay(Counted.failures(counted)))
      rule.after(Counted.failures(failed)) == expected
    })

  test("law: round-robin admits at most the room, at most each queue's waiting and quota, and shares fairly"):
    holds(Prop.forAll(queues, Gen.choose(-2, 30)) { (asked, room) =>
      val named = asked.zipWithIndex.map { case ((waiting, quota), index) =>
        queue(name = s"m$index", waiting = waiting, quota = quota)
      }
      val admitted = Admission.roundRobin.admitted(named, Counted.places(room))
      val starts = named.map(queue => Admission.Places.counted(admitted(queue.manager)).toInt)
      val demands = asked.map((waiting, quota) => waiting.min(quota).max(0))
      val open = starts.zip(demands).filter((start, demand) => start < demand).map(_._1)
      starts.sum <= room.max(0) && starts.zip(demands).forall((start, demand) => start >= 0 && start <= demand) &&
      (open.isEmpty || open.max - open.min <= 1) && (open.isEmpty || starts.sum == room.max(0)) &&
      starts.zip(demands).forall((start, demand) => open.isEmpty || start >= demand.min(open.min))
    })

  test("examples: three queues share four places one by one, a full queue gives its turn away"):
    val admitted = Admission.roundRobin.admitted(
      Vector(
        queue(name = "review", waiting = 10, quota = 10),
        queue(name = "enrich", waiting = 1, quota = 10),
        queue(name = "seed", waiting = 10, quota = 1)
      ),
      Admission.Places(4)
    )
    assertEquals(
      Vector("review", "enrich", "seed").map(name => Admission.Places.counted(admitted(Counted.manager(name)))),
      Vector(BigInt(2), BigInt(1), BigInt(1))
    )

object ItemDecisionLawSuite:
  import Manager.Item.Status

  def MasterEdges: Set[(Status, Status)] = Set(
    Status.Pending -> Status.Active,
    Status.Pending -> Status.Held,
    Status.Pending -> Status.Done,
    Status.Pending -> Status.Stopped,
    Status.Pending -> Status.Cancelled,
    Status.Held -> Status.Pending,
    Status.Held -> Status.Done,
    Status.Held -> Status.Stopped,
    Status.Held -> Status.Cancelled,
    Status.Active -> Status.Pending,
    Status.Active -> Status.Held,
    Status.Active -> Status.Done,
    Status.Active -> Status.Stopped,
    Status.Active -> Status.Failed,
    Status.Active -> Status.Cancelled
  )

  def queues: Gen[Vector[(Int, Int)]] =
    Gen.choose(0, 8).flatMap(size => Gen.listOfN(size, Gen.zip(Gen.choose(-2, 12), Gen.choose(-1, 6))).map(_.toVector))

  def retries(base: Int, cap: Int, maxFailures: Int): Manager.Retries =
    Manager.Retries(base = Counted.minutes(base), cap = Counted.minutes(cap), maxFailures = Counted.count(maxFailures))

  def queue(name: String, waiting: Int, quota: Int): Admission.Queue =
    Admission.Queue(Counted.manager(name), waiting = Counted.places(waiting), quota = Counted.places(quota))

  private object Counted extends Newtype[Int, Pure]:
    def failures(raw: Int): Manager.Item.Failures = Manager.Item.Failures.lift.carried(carry(raw))
    def minutes(raw: Int): Manager.Config.Minutes = Manager.Config.Minutes.lift.carried(carry(raw))
    def count(raw: Int): Manager.Config.Count = Manager.Config.Count.lift.carried(carry(raw))
    def places(raw: Int): Admission.Places = Admission.Places.lift.carried(carry(raw))
    def manager(raw: String): Manager.Id = Named.manager(raw)

  private object Named extends Newtype[String, Pure]:
    def manager(raw: String): Manager.Id = Manager.Id.lift.carried(carry(raw))
