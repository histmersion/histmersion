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

  def retries(base: Int, cap: Int, maxFailures: Int): Manager.Retries =
    Manager.Retries(base = Counted.minutes(base), cap = Counted.minutes(cap), maxFailures = Counted.count(maxFailures))

  private object Counted extends Newtype[Int, Pure]:
    def failures(raw: Int): Manager.Item.Failures = Manager.Item.Failures.lift.carried(carry(raw))
    def minutes(raw: Int): Manager.Config.Minutes = Manager.Config.Minutes.lift.carried(carry(raw))
    def count(raw: Int): Manager.Config.Count = Manager.Config.Count.lift.carried(carry(raw))
