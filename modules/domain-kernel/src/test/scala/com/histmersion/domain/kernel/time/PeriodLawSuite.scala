package com.histmersion.domain.kernel.time

import com.histmersion.domain.kernel.problem.Outcome
import com.histmersion.util.nonempty.NonEmptyVector
import munit.FunSuite

final class PeriodLawSuite extends FunSuite:
  test("a period runs from its start to its end, both inclusive, one year long when they are equal"):
    assertEquals(
      Period.from(Year(-1274L), Year(-1200L)).map(period => (period.start, period.end)),
      Right((Year(-1274L), Year(-1200L)))
    )
    assertEquals(Period.from(Year(-1L), Year(-1L)).map(_.end), Right(Year(-1L)))
    assertEquals(Period.from(Year(-1L), Year(1L)).map(_.start), Right(Year(-1L)))

  test("a period that ends before it starts is refused as a usage problem, never swapped"):
    assertEquals(
      Period.from(Year(1L), Year(-1L)),
      Left(NonEmptyVector.one(Period.Problem.EndsBeforeStart(start = Year(1L), end = Year(-1L))))
    )
    assertEquals(Period.Problem.EndsBeforeStart(Year(2L), Year(1L)).outcome, Outcome.Usage)

  test("a period is built only through from"):
    assert(compileErrors("Period(Year(2L), Year(1L))").nonEmpty)
    assert(compileErrors("new Period(Year(2L), Year(1L))").nonEmpty)
