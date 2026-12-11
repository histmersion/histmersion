package com.histmersion
package domain.catalogue.events

import munit.FunSuite

final class EventPrecisionSuite extends FunSuite:
  test("stored central zero retains the original 1 BCE display"):
    Vector((-1L, "1 BCE"), (0L, "1 BCE"), (1L, "1 CE")).foreach { (number, expected) =>
      assertEquals(Event.Central.yearText(Event.Central.lifted(number)), expected)
      assertEquals(
        EventPrecision
          .note(Some(Event.Central.lifted(number)), Some(Event.PlusMinus(150L)), None)
          .map(Event.Geo.Dating.rawOf),
        Some(s"$expected ± 150")
      )
    }
