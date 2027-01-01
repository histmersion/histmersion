package com.histmersion
package web.explore.results

import api.kernel.time.Year

import munit.FunSuite

final class TallySuite extends FunSuite:
  private def sources(shown: Int, total: Int): Tally = Tally(shown = shown, total = total, noun = Tally.Noun.Source)

  test("a partial page says which rows are shown of how many, as master's count line"):
    assertEquals(sources(shown = 20, total = 285).line(Vector.empty), "showing 1–20 of 285 sources")

  test("a whole answer says only its count, in the singular for one"):
    assertEquals(Tally(shown = 3, total = 3, noun = Tally.Noun.Event).line(Vector.empty), "3 events")
    assertEquals(Tally(shown = 1, total = 1, noun = Tally.Noun.Article).line(Vector.empty), "1 article")

  test("an empty answer says there are none"):
    assertEquals(Tally(shown = 0, total = 0, noun = Tally.Noun.Picture).line(Vector.empty), "no pictures")

  test("extras follow the count, the empty ones dropped"):
    assertEquals(Tally(shown = 2, total = 2, noun = Tally.Noun.Place).line(Vector("", "x → y")), "2 places · x → y")

  test("the more button offers one page or what is left, whichever is smaller"):
    assertEquals(sources(shown = 20, total = 285).more(20), Some("show 20 more (265 left)"))
    assertEquals(sources(shown = 280, total = 285).more(20), Some("show 5 more (5 left)"))
    assertEquals(sources(shown = 285, total = 285).more(20), None)

  test("the span reads from and to, with an ellipsis for an open end, and nothing without either"):
    assertEquals(Tally.span(from = None, to = None), "")
    assertEquals(Tally.span(from = Some(Year(-1200L)), to = None), s"${Year(-1200L).reckoned} → …")
