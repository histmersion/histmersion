package com.histmersion.api.kernel.time

import munit.FunSuite

final class YearReckonedSuite extends FunSuite:
  test("a year reads BCE when negative, CE when positive, and year 0 as 1 BCE, as master's YearFmt"):
    assertEquals(Year(-1700L).reckoned, "1700 BCE")
    assertEquals(Year(1990L).reckoned, "1990 CE")
    assertEquals(Year(0L).reckoned, "1 BCE")

  test("a span needs both ends; one year spans itself"):
    assertEquals(Year.span(start = Some(Year(-1700L)), end = Some(Year(-1100L))), "1700 BCE–1100 BCE")
    assertEquals(Year.span(start = Some(Year(-1200L)), end = Some(Year(-1200L))), "1200 BCE")
    assertEquals(Year.span(start = Some(Year(-1200L)), end = None), "")
    assertEquals(Year.span(start = None, end = None), "")
