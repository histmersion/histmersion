package com.histmersion.kernel.boundary.db

import com.histmersion.domain.kernel.time.{Period, Year}
import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

final class PeriodDbSuite extends FunSuite:
  private def holds(property: Prop): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(2_000), property)
    assert(result.passed, result.status.toString)

  private val historical: Gen[Long] =
    Gen.oneOf(Gen.choose(-5_000_000L, -1L), Gen.choose(1L, 1_000_000L), Gen.oneOf(-1L, 1L, -5_000_000L, 1_000_000L))

  private val periods: Gen[Period] =
    for
      a <- historical
      b <- historical
    yield
      val start = Year.lift.parse(math.min(a, b)).getOrElse(fail("not a year"))
      val end = Year.lift.parse(math.max(a, b)).getOrElse(fail("not a year"))
      Period.from(start = start, end = end).getOrElse(fail("not a period"))

  private def period(start: Long, end: Long): Period =
    Year.lift
      .parse(start)
      .toOption
      .zip(Year.lift.parse(end).toOption)
      .flatMap((first, last) => Period.from(first, last).toOption)
      .getOrElse(fail(s"[$start, $end] is not a period"))

  test("a period is stored half-open, its upper bound one past its end"):
    assertEquals(PeriodDb.text(period(start = -1274L, end = -1200L)), "[-1274,-1199)")
    assertEquals(PeriodDb.text(period(start = -1L, end = -1L)), "[-1,0)")
    assertEquals(PeriodDb.text(period(start = 1990L, end = 1990L)), "[1990,1991)")

  test("every bounded period reads back as itself: the upper bound is read as upper - 1"):
    holds(Prop.forAll(periods)(stored => PeriodDb.period(PeriodDb.text(stored)).contains(stored)))
    assertEquals(PeriodDb.period("[-1274,-1199)"), Some(period(start = -1274L, end = -1200L)))
    assertEquals(PeriodDb.period("[-2800000,2027)"), Some(period(start = -2_800_000L, end = 2026L)))
    assertEquals(PeriodDb.period("[-5000001,-4000000)"), None)

  test("an empty, unbounded, year-0 or reversed range is no period, never a default"):
    List("empty", "(,5)", "[3,)", "[0,3)", "[5,3)", "[1,1)", "[-1,1)", "[1,2]", "[99999999999999999999,1)")
      .foreach(text => assertEquals(PeriodDb.period(text), None, text))
