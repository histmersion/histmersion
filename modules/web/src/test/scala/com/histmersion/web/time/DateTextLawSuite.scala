package com.histmersion
package web.time

import kernel.boundary.dom.DomText
import web.time.DateText.given

import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

import java.time.LocalDate

final class DateTextLawSuite extends FunSuite:
  test("dates round-trip as ISO dates across deep and future years"):
    val result = Test.check(
      Test.Parameters.default.withMinSuccessfulTests(300),
      Prop.forAll(Gen.choose(LocalDate.of(1, 1, 1).toEpochDay, LocalDate.of(9999, 12, 31).toEpochDay)) { day =>
        val value = LocalDate.ofEpochDay(day)
        val boundary = summon[DomText[LocalDate]]
        boundary.read(boundary.write(value)).contains(value)
      }
    )
    assert(result.passed, result.status.toString)

  test("an ISO date is written as such and a malformed one is refused"):
    assertEquals(summon[DomText[LocalDate]].write(LocalDate.of(2026, 10, 27)), "2026-10-27")
    assert(summon[DomText[LocalDate]].read("2026-13-01").isLeft)
