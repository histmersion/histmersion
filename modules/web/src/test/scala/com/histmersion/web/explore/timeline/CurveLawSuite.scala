package com.histmersion
package web.explore.timeline

import api.kernel.time.Year
import api.library.search.Histogram
import api.settings.instance.UiConfig
import web.explore.Filter

import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

final class CurveLawSuite extends FunSuite:
  private def holds(property: Prop): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(300), property)
    assert(result.passed, result.status.toString)

  private val time =
    UiConfig.Time(min = Year(-12000L), max = Year(2026L), defaultFrom = Year(-3500L), defaultTo = Year(-500L))
  private val limits = Interval.Limits.configured(time)

  private def year(number: Long): Year = Filter.present[Year](number.toString).getOrElse(Year(1L))

  private def count(number: Int): Histogram.Count =
    Filter.present[Histogram.Count](number.toString).getOrElse(Histogram.Count(0))

  private val counts: Gen[Vector[Int]] =
    Gen.choose(2, 60).flatMap(n => Gen.listOfN(n, Gen.choose(0, 500))).map(_.toVector)

  private def curveOf(tallies: Vector[Int]): Curve =
    val shown = Interval.of(from = Some(year(-3500L)), to = Some(year(-500L)), fallback = time, limits = limits)
    val width = 3000L / tallies.size
    val buckets = tallies.zipWithIndex.map { (tally, index) =>
      Histogram.Bucket(
        start = year(-3500L + index * width),
        end = year(-3500L + (index + 1) * width - 1),
        count = count(tally)
      )
    }
    Curve.of(Bar.of(shown, buckets))

  test("the monotone curve never overshoots: each segment's control points stay between its two ends' heights"):
    holds(Prop.forAll(counts) { tallies =>
      val curve = curveOf(tallies)
      val slopes = Curve.tangents(curve.points)
      curve.points.indices.drop(1).forall { index =>
        val from = curve.points(index - 1)
        val to = curve.points(index)
        val third = (to.x - from.x) / 3
        val low = from.y.min(to.y) - 1e-6
        val high = from.y.max(to.y) + 1e-6
        val first = from.y + third * slopes(index - 1)
        val second = to.y - third * slopes(index)
        first >= low && first <= high && second >= low && second <= high
      }
    })

  test("the curve stays inside the strip: no point under the baseline or above the top"):
    holds(Prop.forAll(counts) { tallies =>
      curveOf(tallies).points.forall(point => point.y <= Curve.height && point.y >= Curve.top - 1e-9)
    })

  test("the largest count reaches the top and no count reaches the baseline unless it is zero"):
    val curve = curveOf(Vector(0, 5, 10, 5))
    assertEquals(curve.points.map(_.y).min, Curve.top)
    assertEquals(curve.points.head.y, Curve.height)

  test("points run left to right, and the hover finds the point nearest the pointer"):
    holds(Prop.forAll(counts, Gen.choose(0, 1000)) { (tallies, at) =>
      val curve = curveOf(tallies)
      val pointer = Fraction.ratio(part = at.toDouble, whole = 1000.0)
      val found = curve.nearest(pointer)
      val x = pointer.share * Curve.width
      curve.points.map(_.x) == curve.points.map(_.x).sorted &&
      found.forall(near => curve.points.forall(other => (near.x - x).abs <= (other.x - x).abs + 1e-9))
    })

  test("the area closes along the baseline; an empty curve draws nothing"):
    val curve = curveOf(Vector(1, 2, 3))
    assert(curve.area.startsWith("M "))
    assert(curve.area.endsWith(" Z"))
    assert(curve.line.startsWith("M "))
    assertEquals(Curve(Vector.empty).area, "")
    assertEquals(Curve(Vector.empty).line, "")

  test("numbers in a path are written without the locale and with at most two decimals"):
    assertEquals(Curve.number(1.0), "1")
    assertEquals(Curve.number(2.345), "2.35")
    assertEquals(Curve.number(-0.5), "-0.5")

  test("marks are round historical years inside the span, never year 0, oldest first"):
    val shown = Interval.of(from = Some(year(-3500L)), to = Some(year(-500L)), fallback = time, limits = limits)
    assertEquals(
      Astronomical.marks(first = shown.start, end = shown.end, most = 6).map(_.historical.reckoned),
      Vector("3500 BCE", "3000 BCE", "2500 BCE", "2000 BCE", "1500 BCE", "1000 BCE", "500 BCE")
    )
    assertEquals(Timeline.marked(shown).last.historical.reckoned, "1000 BCE")
    val across = Interval.of(from = Some(year(-30L)), to = Some(year(30L)), fallback = time, limits = limits)
    assert(!Astronomical.marks(first = across.start, end = across.end, most = 6).map(_.historical).contains(Year(0L)))
    holds(Prop.forAll(Gen.choose(-12000L, 2000L), Gen.choose(1L, 5000L), Gen.choose(1, 12)) { (from, length, most) =>
      val to = (from + length).min(2026L)
      val span = Interval.of(from = Some(year(from)), to = Some(year(to)), fallback = time, limits = limits)
      val marked = Astronomical.marks(first = span.start, end = span.end, most = most)
      marked.forall(mark => span.holds(mark)) && marked == marked.sortBy(_.historical)
    })

  test("a handle drag moves only its own edge; a pan keeps the length; a click outside does not drag"):
    val shown = Interval.of(from = Some(year(-3500L)), to = Some(year(-500L)), fallback = time, limits = limits)
    val whole = limits.whole
    val start = whole.place(shown.start)
    val end = whole.place(shown.end)
    val grip = Fraction.ratio(part = 0.005, whole = 1.0)
    assertEquals(Timeline.Drag.of(at = start, start = start, end = end, grip = grip), Timeline.Drag.StartHandle(start))
    assertEquals(Timeline.Drag.of(at = end, start = start, end = end, grip = grip), Timeline.Drag.EndHandle(end))
    val inside = Fraction.ratio(part = (start.share + end.share) / 2, whole = 1.0)
    assertEquals(Timeline.Drag.of(at = inside, start = start, end = end, grip = grip), Timeline.Drag.Pan(inside))
    val outside = Fraction.ratio(part = 0.01, whole = 1.0)
    assertEquals(Timeline.Drag.of(at = outside, start = start, end = end, grip = grip), Timeline.Drag.Outside(outside))
    val later = Fraction.ratio(part = inside.share + 0.02, whole = 1.0)
    val panned = Timeline.Drag.Pan(inside).moved(later, shown, limits)
    assertEquals(panned.length, shown.length)
    val narrowed = Timeline.Drag.EndHandle(end).moved(inside, shown, limits)
    assertEquals(narrowed.start, shown.start)
