package com.histmersion
package kernel.boundary.db

import domain.kernel.time.{Period, Year}

import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

import scala.math.{max, min}

final class PeriodDbSuite extends FunSuite:
  private def holds(property: Prop): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(2_000), property)
    assert(result.passed, result.status.toString)

  private val historical: Gen[Long] =
    Gen.oneOf(Gen.choose(-10_000_000L, -1L), Gen.choose(1L, 1_000_000L), Gen.oneOf(-1L, 1L, -10_000_000L, 1_000_000L))

  private val periods: Gen[Period] =
    for
      a <- historical
      b <- historical
    yield
      val start = Year.lift.parse(min(a, b)).getOrElse(fail("not a year"))
      val end = Year.lift.parse(max(a, b)).getOrElse(fail("not a year"))
      Period.from(start = start, end = end).getOrElse(fail("not a period"))

  private def period(start: Long, end: Long): Period =
    Year.lift
      .parse(start)
      .toOption
      .zip(Year.lift.parse(end).toOption)
      .flatMap((first, last) => Period.from(start = first, end = last).toOption)
      .getOrElse(fail(s"[$start, $end] is not a period"))

  test("a period is stored half-open, its upper bound one past its end"):
    assertEquals(PeriodDb.text(period(start = -1274L, end = -1200L)), "[-1274,-1199)")
    assertEquals(PeriodDb.text(period(start = -1L, end = -1L)), "[-1,0)")
    assertEquals(PeriodDb.text(period(start = 1990L, end = 1990L)), "[1990,1991)")

  test("every bounded period reads back as itself: the upper bound is read as upper - 1"):
    holds(Prop.forAll(periods)(stored => PeriodDb.period(PeriodDb.text(stored)).contains(stored)))
    assertEquals(PeriodDb.period("[-1274,-1199)"), Some(period(start = -1274L, end = -1200L)))
    assertEquals(PeriodDb.period("[-2800000,2027)"), Some(period(start = -2_800_000L, end = 2026L)))
    assertEquals(PeriodDb.period("[-10000000,-9999999)"), Some(period(start = -10_000_000L, end = -10_000_000L)))
    assertEquals(PeriodDb.period("[-10000001,-9999999)"), None)

  test("the Zanclean flood reads its inclusive end from the exclusive stored upper bound"):
    val zanclean = period(start = -5_340_001L, end = -5_310_002L)
    assertEquals(PeriodDb.period("[-5340001,-5310001)"), Some(zanclean))
    assertEquals(PeriodDb.text(zanclean), "[-5340001,-5310001)")

  test("an empty, unbounded, year-0 or reversed range is no period, never a default"):
    List("empty", "(,5)", "[3,)", "[0,3)", "[5,3)", "[1,1)", "[-1,1)", "[1,2]", "[99999999999999999999,1)")
      .foreach(text => assertEquals(PeriodDb.period(text), None, text))

  test("optional period bounds round trip, including either open side and BCE ends"):
    holds(Prop.forAll(periods) { period =>
      Vector(
        (None, None),
        (Some(period.start), None),
        (None, Some(period.end)),
        (Some(period.start), Some(period.end))
      ).forall((start, end) => PeriodDb.bounds(PeriodDb.text(start = start, end = end)).contains(start -> end))
    })
    assertEquals(PeriodDb.text(start = None, end = Some(Year(-1L))), "(,0)")
    assertEquals(PeriodDb.bounds("(,0)"), Some(None -> Some(Year(-1L))))

  test("invalid optional bounds are refused without turning them into an open period"):
    Vector("empty", "[0,)", "(,1)", "[5,3)", "[1,2]", "(,99999999999999999999)", "[1000001,)")
      .foreach(text => assertEquals(PeriodDb.bounds(text), None, text))

  test("a span outside history is one with a year 0 or a year beyond the bounds, open or closed"):
    Vector("[0,5)", "[-9,1)", "[0,)", "(,1)", "[-14000001,-3)", "[1000001,)")
      .foreach(text => assert(PeriodDb.outsideHistory(text), text))
    Vector("empty", "[5,3)", "[1,2]", "[-3,7)", "(,)", "garbage")
      .foreach(text => assert(!PeriodDb.outsideHistory(text), text))
