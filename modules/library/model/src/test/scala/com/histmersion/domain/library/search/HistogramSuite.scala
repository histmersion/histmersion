package com.histmersion
package domain.library.search

import domain.kernel.time.Year
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

final class HistogramSuite extends FunSuite:
  private val limits = Histogram.Limits(
    window = Histogram.Window(earliest = Year(-12000L), latest = Year(2026L), from = Year(-3500L), to = Year(-500L)),
    most = Histogram.Count(2000),
    depth = Histogram.Depth(2),
    samples = Histogram.Samples(3)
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
        (Histogram.Edge(1L), Histogram.Edge(9L), Histogram.Count(1))
      )
    )
    assertEquals(
      Histogram.counted(spans, bins, Histogram.Unit.Starts).map(_.count),
      Vector(Histogram.Count(1), Histogram.Count(0), Histogram.Count(0), Histogram.Count(1))
    )

  test("a window needing more bins than allowed is refused with what it needs"):
    val few = Histogram.Limits(
      window = limits.window,
      most = Histogram.Count(3),
      depth = limits.depth,
      samples = limits.samples
    )
    assertEquals(
      Histogram.bins(from = Year(-25L), to = Year(5L), width = Histogram.Width(10L), limits = few),
      Left(Histogram.Refusal.TooManyBins(needed = BigInt(4), width = Histogram.Width(10L), most = Histogram.Count(3)))
    )

  test("no histogram of any historical span has a zero boundary or a zero-only bucket"):
    val years = Gen.oneOf(Gen.choose(-10_000_000L, -1L), Gen.choose(1L, 1_000_000L))
    val widths = Gen.oneOf(1L, 2L, 10L, 100L, 1000L, 5000L)
    val property = Prop.forAll(years, years, widths) { (one, other, width) =>
      val fitting = width.max((one - other).abs / 1000L + 1L)
      val from = Year.fromLong(one).getOrElse(fail("the generated lower year is historical"))
      val to = Year.fromLong(other).getOrElse(fail("the generated upper year is historical"))
      val bins = Histogram.bins(
        from = from,
        to = to,
        width = Histogram.Width.lift.carried(WidthInput.of(fitting)),
        limits = limits
      )
      bins match
        case Left(_)     => false
        case Right(made) =>
          val found = Histogram.counted(Vector.empty, made, Histogram.Unit.Sources)
          found.nonEmpty && found.forall(bin => bin.start != Histogram.Edge(0L) && bin.end != Histogram.Edge(0L))
    }
    val checked = Test.check(Test.Parameters.default.withMinSuccessfulTests(5000), property)
    assert(checked.passed, checked.status.toString)

  private type WidthInput = WidthInput.T
  private object WidthInput extends Newtype[Long, Pure]:
    def of(width: Long): WidthInput = carry(width)

  test("a unit and an axis are named by their words; no word is the default; another word names none"):
    assertEquals(Histogram.UnitWord.unit(None), Some(Histogram.Unit.Sources))
    assertEquals(Histogram.UnitWord.unit(Some(Histogram.UnitWord(" Starts "))), Some(Histogram.Unit.Starts))
    assertEquals(Histogram.UnitWord.unit(Some(Histogram.UnitWord("nonsense"))), None)
    inline def grouping(inline word: String): Option[Histogram.Grouping] =
      Histogram.AxisWord.grouping(Some(Histogram.AxisWord(word)))
    assertEquals(Histogram.AxisWord.grouping(None), Some(Histogram.Grouping.Time))
    assertEquals(grouping(" "), Some(Histogram.Grouping.Time))
    assertEquals(grouping("time"), Some(Histogram.Grouping.Time))
    assertEquals(grouping(" Region "), Some(Histogram.Grouping.Region))
    assertEquals(grouping("time, region"), Some(Histogram.Grouping.TimeRegion))
    assertEquals(grouping("REGION,TIME"), Some(Histogram.Grouping.RegionTime))
    assertEquals(grouping("time,time"), None)
    assertEquals(grouping(","), None)
    assertEquals(grouping("nonsense"), None)

  test("a refused grouping retains the requested word and every known grouping parses"):
    assertEquals(
      Histogram.AxisWord.parsed(Some(Histogram.AxisWord("nonsense"))),
      Left(Histogram.Refusal.UnknownGrouping(Histogram.AxisWord("nonsense")))
    )
    assertEquals(Histogram.AxisWord.parsed(None), Right(Histogram.Grouping.Time))
    Histogram.Grouping.values.foreach(grouping =>
      assertEquals(Histogram.AxisWord.parsed(Some(grouping.word)), Right(grouping))
    )

  test("the tree's depth is the one asked, else the configured one, within 1 to 3; its samples within 0 to 5"):
    assertEquals(Histogram.Depth.chosen(None, Histogram.Depth(2)), Histogram.Depth(2))
    assertEquals(Histogram.Depth.chosen(Some(Histogram.Depth(0)), Histogram.Depth(2)), Histogram.Depth(2))
    assertEquals(Histogram.Depth.chosen(Some(Histogram.Depth(9)), Histogram.Depth(2)), Histogram.Depth(3))
    assertEquals(Histogram.Depth.chosen(None, Histogram.Depth(-4)), Histogram.Depth(1))
    assertEquals(Histogram.Samples.chosen(None, Histogram.Samples(3)), Histogram.Samples(3))
    assertEquals(Histogram.Samples.chosen(Some(Histogram.Samples(0)), Histogram.Samples(3)), Histogram.Samples(0))
    assertEquals(Histogram.Samples.chosen(Some(Histogram.Samples(8)), Histogram.Samples(3)), Histogram.Samples(5))
    assertEquals(Histogram.Samples.chosen(Some(Histogram.Samples(-1)), Histogram.Samples(3)), Histogram.Samples(0))
