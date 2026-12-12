package com.histmersion
package domain.catalogue.events

import domain.kernel.time.Year

import munit.FunSuite

final class EventDatingSuite extends FunSuite:
  private val limits = EventDating.Limits(present = Year(2026L), floor = None)

  private def bound(lo: Year, hi: Year): EventDating.Bound = EventDating.Bound(lo = lo, hi = hi)

  test("a central year and its margin cross the missing year zero"):
    assertEquals(
      EventDating.year(Event.Central.lifted(-1610L), Some(Event.PlusMinus.lifted(14L))),
      Right(bound(lo = Year(-1624L), hi = Year(-1596L)))
    )
    assertEquals(
      EventDating.year(Event.Central.lifted(-1L), Some(Event.PlusMinus.lifted(2L))),
      Right(bound(lo = Year(-3L), hi = Year(2L)))
    )
    assertEquals(
      EventDating.year(Event.Central.lifted(79L), None),
      Right(bound(lo = Year(79L), hi = Year(79L)))
    )

  test("a span of a start and an end keeps the core only when the start ends before the end begins"):
    assertEquals(
      EventDating.spanOf(
        start = Some(bound(lo = Year(-1630L), hi = Year(-1620L))),
        end = Some(bound(lo = Year(-1600L), hi = Year(-1590L)))
      ),
      Event.TimeSpan(
        notBefore = Some(Year(-1630L)),
        beginBy = Some(Year(-1620L)),
        endFrom = Some(Year(-1600L)),
        notAfter = Some(Year(-1590L))
      )
    )
    assertEquals(
      EventDating.spanOf(start = Some(bound(lo = Year(-1624L), hi = Year(-1596L))), end = None),
      Event.TimeSpan(notBefore = Some(Year(-1624L)), notAfter = Some(Year(-1596L)))
    )
    assertEquals(EventDating.spanOf(start = None, end = None), Event.TimeSpan())

  test("clamp holds every bound between the catalogue's floor and the present year"):
    val span = Event.TimeSpan(notBefore = Some(Year(-12000L)), notAfter = Some(Year(2100L)))
    assertEquals(
      EventDating.clamp(span, EventDating.Limits(present = Year(2026L), floor = Some(Year(-10000L)))),
      Event.TimeSpan(notBefore = Some(Year(-10000L)), notAfter = Some(Year(2026L)))
    )
    assertEquals(
      EventDating.clamp(span, limits),
      Event.TimeSpan(notBefore = Some(Year(-12000L)), notAfter = Some(Year(2026L)))
    )
