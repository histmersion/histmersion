package com.histmersion
package domain.kernel.time

import kernel.Newtype
import kernel.verified.time.AstronomicalYear

import io.github.iltotore.iron.RuntimeConstraint
import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

final class YearLawSuite extends FunSuite:
  private object BeforePresent extends Newtype[Long, Pure]:
    def of(value: Long): Year.CalibratedBP = Year.CalibratedBP.lift.carried(carry(value))
  private val anyYear: Gen[Long] =
    Gen.oneOf(
      Gen.choose(Long.MinValue, Long.MaxValue),
      Gen.choose(-10_000_002L, 1_000_002L),
      Gen.oneOf(0L, -1L, 1L, -10_000_000L, 1_000_000L, -10_000_001L, 1_000_001L)
    )

  private def holds(property: Prop): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(2_000), property)
    assert(result.passed, result.status.toString)

  test("the run-time constraint is the predicate kernel-verified proves"):
    val runTime = summon[RuntimeConstraint[Long, Historical]]
    holds(Prop.forAll(anyYear)(year => runTime.test(year) == AstronomicalYear.isHistorical(year)))

  test("runtime years are parsed with the proved historical bounds"):
    holds(Prop.forAll(anyYear)(year => Year.fromLong(year).isRight == AstronomicalYear.isHistorical(year)))
    assertEquals(Year.fromLong(-1L), Right(Year(-1L)))
    assertEquals(Year.fromLong(1L), Right(Year(1L)))

  test("the compile-time constraint agrees with the proved predicate on every year"):
    holds(Prop.forAll(anyYear)(year => Historical.compileTime.test(year) == AstronomicalYear.isHistorical(year)))

  test("a historical literal is a year; year 0 and years beyond the bounds do not compile"):
    assert(Year(-1274L).isBeforeCommonEra)
    assert(!Year(1990L).isBeforeCommonEra)
    assert(compileErrors("Year(0L)").contains("a historical year"))
    assert(compileErrors("Year(1_000_001L)").contains("a historical year"))
    assert(compileErrors("Year(-10_000_001L)").contains("a historical year"))
    assert(Year(-10_000_000L).isBeforeCommonEra)
    assert(Year(-5_340_001L).isBeforeCommonEra)
    assert(Year(-5_310_002L).isBeforeCommonEra)
    assert(Year(-2_800_000L).isBeforeCommonEra)

  test("the run-time predicate accepts the earliest and Zanclean years and refuses the preceding year"):
    val runTime = summon[RuntimeConstraint[Long, Historical]]
    assert(runTime.test(-10_000_000L))
    assert(runTime.test(-5_340_001L))
    assert(runTime.test(-5_310_002L))
    assert(!runTime.test(-10_000_001L))

  test("years order as their numbers, 1 BCE before 1 CE"):
    assert(Year(1L).follows(Year(-1L)))
    assertEquals(List(Year(3L), Year(-5L), Year(1L)).sorted, List(Year(-5L), Year(1L), Year(3L)))

  test("calibrated BP crosses directly from 1 CE to 1 BCE and respects both historical bounds"):
    val examples = Vector(
      0L -> Year(1950L),
      1949L -> Year(1L),
      1950L -> Year(-1L),
      1951L -> Year(-2L),
      10_001_949L -> Year(-10_000_000L),
      -998_050L -> Year(1_000_000L)
    )
    examples.foreach { (bp, expected) =>
      assertEquals(
        Year.CalibratedBP.historical(BeforePresent.of(bp)),
        Right(expected)
      )
    }
    Vector(Long.MinValue, Long.MaxValue, -998_051L, 10_001_950L).foreach { outside =>
      assert(Year.CalibratedBP.historical(BeforePresent.of(outside)).isLeft)
    }
