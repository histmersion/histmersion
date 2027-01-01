package com.histmersion
package web.explore

import api.kernel.time.Year
import api.samples.settings.SettingsSamples

import munit.FunSuite

final class PublishedRangeSuite extends FunSuite:
  private val range = PublishedRange(least = 1900L, most = 2000L)

  test("the slider's range comes from the configured publication years"):
    assertEquals(PublishedRange.of(SettingsSamples.uiConfig), PublishedRange(least = 100L, most = 1000L))

  test("an unset end sits at its edge of the range"):
    assertEquals(range.from(Filter.none), 1900L)
    assertEquals(range.to(Filter.none), 2000L)
    assertEquals(range.share(1950L), 0.5)
    assertEquals(range.at(0.25), 1925L)
    assertEquals(range.share(1800L), 0.0)

  test("a press moves the nearer end, and a drag never crosses the other end"):
    val set = Filter.none.published(start = Some(Year(1920L)), end = Some(Year(1980L)))
    assertEquals(range.end(set, 0.1), PublishedRange.End.From)
    assertEquals(range.end(set, 0.9), PublishedRange.End.To)
    val moved = range.dragged(set, PublishedRange.End.From, 0.95)
    assertEquals((moved.yearFrom, moved.yearTo), (Some(Year(1980L)), Some(Year(1980L))))
    val later = range.dragged(set, PublishedRange.End.To, 0.5)
    assertEquals(later.yearTo, Some(Year(1950L)))

  test("the keys step a handle by a year, a decade or to an edge, inside the range"):
    assertEquals(FiltersPanel.stepped("ArrowRight", 1950L, range), Some(1951L))
    assertEquals(FiltersPanel.stepped("PageDown", 1905L, range), Some(1900L))
    assertEquals(FiltersPanel.stepped("End", 1950L, range), Some(2000L))
    assertEquals(FiltersPanel.stepped("x", 1950L, range), None)
