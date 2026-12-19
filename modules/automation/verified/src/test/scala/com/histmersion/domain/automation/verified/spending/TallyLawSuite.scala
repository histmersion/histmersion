package com.histmersion
package domain.automation.verified.spending

import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

final class TallyLawSuite extends FunSuite:
  private def holds(property: Prop): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(5_000), property)
    assert(result.passed, result.status.toString)

  private val amounts: Gen[BigInt] =
    Gen.oneOf(Gen.choose(-3L, 2_000L), Gen.choose(0L, Long.MaxValue), Gen.oneOf(0L, 1L, 999L)).map(BigInt(_))

  private val tallies: Gen[Tally] =
    for
      cap <- amounts
      settled <- amounts
      reserved <- amounts
    yield Tally(cap = cap, settled = settled, reserved = reserved)

  private val withinTallies: Gen[Tally] =
    for
      cap <- Gen.choose(0L, 10_000L)
      settled <- Gen.choose(0L, cap)
      reserved <- Gen.choose(0L, cap - settled)
    yield Tally(cap = BigInt(cap), settled = BigInt(settled), reserved = BigInt(reserved))

  test("an admitted reservation keeps settled plus reserved within the cap; a refused one changes nothing"):
    holds(Prop.forAll(tallies, amounts) { (tally, bound) =>
      val result = Tally.reserving(tally, bound)
      if Tally.admits(tally, bound) then
        Tally.within(result) && result.reserved == tally.reserved + bound && result.settled == tally.settled
      else Tally.same(tally = result, other = tally)
    })

  test("settling within the bound stays within the cap and gives back exactly the unused part"):
    holds(Prop.forAll(withinTallies, Gen.choose(0L, 10_000L), Gen.choose(0, 100)) { (tally, asked, percent) =>
      val bound = BigInt(asked).min(tally.reserved)
      val actual = bound * percent / 100
      val result = Tally.settling(tally, bound = bound, actual = actual)
      Tally.within(result) && Tally.available(result) == Tally.available(tally) + (bound - actual) &&
      result.settled == tally.settled + actual && result.reserved == tally.reserved - bound
    })

  test("reserving then settling the actual use is spending only the actual use"):
    holds(Prop.forAll(withinTallies, Gen.choose(1L, 10_000L), Gen.choose(0, 100)) { (tally, asked, percent) =>
      val bound = BigInt(asked)
      val actual = bound * percent / 100
      val reserved = Tally.reserving(tally, bound)
      Tally.admits(tally, bound) == false || {
        val settled = Tally.settling(reserved, bound = bound, actual = actual)
        Tally.available(settled) == Tally.available(tally) - actual && settled.reserved == tally.reserved
      }
    })

  test("a tally's available amount is never negative, and an aged-out spend never breaks the cap"):
    holds(Prop.forAll(tallies, amounts) { (tally, aged) =>
      val result = Tally.expiring(tally, aged)
      Tally.available(tally) >= 0 && (!Tally.within(tally) || Tally.within(result))
    })

  test("examples: an exact fit, one unit too many, and a release before dispatch"):
    val tally = Tally(cap = BigInt(100), settled = BigInt(60), reserved = BigInt(30))
    assert(Tally.admits(tally, BigInt(10)))
    assert(!Tally.admits(tally, BigInt(11)))
    assert(!Tally.admits(tally, BigInt(0)))
    val released = Tally.settling(Tally.reserving(tally, BigInt(10)), bound = BigInt(10), actual = BigInt(0))
    assert(Tally.same(tally = released, other = tally))
