package com.histmersion
package util.data.exchange

import domain.kernel.time.Year

import munit.FunSuite

final class SpanSuite extends FunSuite:
  private def span(start: Option[Year], end: Option[Year]): Span = Span.from(start = start, end = end).toOption.get

  test("historical spans preserve open bounds and refuse inverted bounds"):
    val before = span(start = None, end = Some(Year(-100)))
    val after = span(start = Some(Year(100)), end = None)
    assertEquals(before.overlaps(after), Span.Overlap.No)
    assertEquals(before.hull(after), span(start = None, end = None))
    assert(Span.from(start = Some(Year(200)), end = Some(Year(100))).isLeft)

  test("narrower spans retain the left span on ties and prefer bounded spans"):
    val bounded = span(start = Some(Year(-100)), end = Some(Year(100)))
    assertEquals(span(start = None, end = None).narrower(bounded), bounded)
    assertEquals(bounded.narrower(span(start = Some(Year(200)), end = Some(Year(400)))), bounded)
    assertEquals(bounded.overlaps(span(start = Some(Year(100)), end = Some(Year(300)))), Span.Overlap.Yes)
