package com.histmersion
package web.explore

import api.kernel.time.Year
import api.personal.{Bookmark, Target}
import kernel.boundary.dom.DomValue

import munit.FunSuite

final class MyPeriodsSuite extends FunSuite:
  private val bronze = MyPeriods.Span(from = Year(-1600L), to = Year(-1100L))

  private def mark(target: Target, label: Option[String]): Bookmark =
    val at = summon[DomValue[Bookmark.At]].read("2026-12-24T12:00:00Z").toOption.get
    Bookmark(
      id = summon[DomValue[Bookmark.Id]].read("00000000-0000-0000-0000-000000000002").toOption.get,
      target = target,
      title = Target.Title("Late Bronze Age"),
      label = label.flatMap(text => summon[DomValue[Bookmark.Label]].read(text).toOption),
      createdAt = at,
      updatedAt = at
    )

  test("only a filter with both years can be kept as a period"):
    assertEquals(MyPeriods.Span.of(Filter.none), None)
    assertEquals(MyPeriods.Span.of(Filter.none.during(start = Some(Year(-1600L)), end = None)), None)
    assertEquals(
      MyPeriods.Span.of(Filter.none.during(start = Some(Year(-1100L)), end = Some(Year(-1600L)))),
      Some(bronze)
    )

  test("a kept period reads back as the same span, and only period bookmarks are my periods"):
    assertEquals(MyPeriods.Span.of(bronze.target), Some(bronze))
    val place = Target(Target.Kind.Point, None, None, None, None, from = Some(Year(1L)), to = Some(Year(2L)), None)
    assertEquals(MyPeriods.Span.of(place), None)
    val kept = mark(bronze.target, Some("Collapse"))
    assertEquals(MyPeriods.periods(Vector(kept, mark(place, None))), Vector(kept))

  test("a period is kept under the name typed, never under a blank one, and shown by it"):
    assertEquals(MyPeriods.kept(bronze, "   "), None)
    val named = MyPeriods.kept(bronze, " Collapse ").getOrElse(fail("not kept"))
    assertEquals(named.target, bronze.target)
    assertEquals(named.title, Some(Target.Title("Collapse")))
    assertEquals(MyPeriods.name(mark(bronze.target, Some("Collapse"))), "Collapse")
    assertEquals(MyPeriods.name(mark(bronze.target, None)), "Late Bronze Age")
