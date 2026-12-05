package com.histmersion.domain.library.search

import com.histmersion.domain.kernel.time.Year
import munit.FunSuite

final class HistogramSuite extends FunSuite:
  private val limits = Histogram.Limits(
    window = Histogram.Window(earliest = Year(-12000L), latest = Year(2026L), from = Year(-3500L), to = Year(-500L)),
    most = Histogram.Count(2000),
    depth = Histogram.Depth(2)
  )

  test("an open window is the configured default; a window beyond the span is clamped; reversed bounds are ordered"):
    assertEquals(Histogram.window(Filter.Bounds.open, limits), (Year(-3500L), Year(-500L)))
    assertEquals(
      Histogram.window(Filter.Bounds(lower = Some(Year(-50000L)), upper = Some(Year(-1000L))), limits),
      (Year(-12000L), Year(-1000L))
    )
    assertEquals(
      Histogram.window(Filter.Bounds(lower = Some(Year(-1000L)), upper = Some(Year(-1700L))), limits),
      (Year(-1700L), Year(-1000L))
    )

  test("the width adapts to the window as master's did"):
    assertEquals(Histogram.Width.fitting(from = Year(-1700L), to = Year(-1100L)), Histogram.Width(10L))
    assertEquals(Histogram.Width.fitting(from = Year(-3500L), to = Year(-500L)), Histogram.Width(100L))
    assertEquals(Histogram.Width.fitting(from = Year(-12000L), to = Year(2026L)), Histogram.Width(1000L))

  test("bins cover the window from a multiple of the width; overlaps count in every bin, starts in one"):
    val bins = Histogram
      .bins(from = Year(-25L), to = Year(5L), width = Histogram.Width(10L), limits = limits)
      .getOrElse(fail("the bins fit"))
    val spans = Vector(
      Histogram.Span(start = Some(Year(-22L)), end = Some(Year(-8L))),
      Histogram.Span(start = None, end = Some(Year(3L))),
      Histogram.Span(start = None, end = None)
    )
    assertEquals(
      Histogram.counted(spans, bins, Histogram.Unit.Sources).map(bin => (bin.start, bin.end, bin.count)),
      Vector(
        (Histogram.Edge(-30L), Histogram.Edge(-21L), Histogram.Count(1)),
        (Histogram.Edge(-20L), Histogram.Edge(-11L), Histogram.Count(1)),
        (Histogram.Edge(-10L), Histogram.Edge(-1L), Histogram.Count(1)),
        (Histogram.Edge(0L), Histogram.Edge(9L), Histogram.Count(1))
      )
    )
    assertEquals(
      Histogram.counted(spans, bins, Histogram.Unit.Starts).map(_.count),
      Vector(Histogram.Count(1), Histogram.Count(0), Histogram.Count(0), Histogram.Count(1))
    )

  test("a window needing more bins than allowed is refused with what it needs"):
    val few = Histogram.Limits(window = limits.window, most = Histogram.Count(3), depth = limits.depth)
    assertEquals(
      Histogram.bins(from = Year(-25L), to = Year(5L), width = Histogram.Width(10L), limits = few),
      Left(Histogram.Refusal.TooManyBins(needed = BigInt(4), width = Histogram.Width(10L), most = Histogram.Count(3)))
    )

  test("a unit and an axis are named by their words; no word is the default; another word names none"):
    assertEquals(Histogram.UnitWord.unit(None), Some(Histogram.Unit.Sources))
    assertEquals(Histogram.UnitWord.unit(Some(Histogram.UnitWord(" Starts "))), Some(Histogram.Unit.Starts))
    assertEquals(Histogram.UnitWord.unit(Some(Histogram.UnitWord("nonsense"))), None)
    assertEquals(Histogram.AxisWord.axis(Some(Histogram.AxisWord("time"))), Some(Histogram.Axis.Time))
    assertEquals(Histogram.AxisWord.axis(Some(Histogram.AxisWord("region"))), None)
