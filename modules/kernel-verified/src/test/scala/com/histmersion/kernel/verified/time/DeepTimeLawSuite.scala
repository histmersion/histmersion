package com.histmersion
package kernel.verified.time

import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

import scala.math.{max, min}

final class DeepTimeLawSuite extends FunSuite:
  private val historical: Gen[Long] =
    Gen.oneOf(
      Gen.choose(-10_000_000L, -1L),
      Gen.choose(1L, 1_000_000L),
      Gen.oneOf(-10_000_000L, -5_340_001L, -5_310_002L, -2_800_000L, -1L, 1L, 1_000_000L)
    )

  private val anyYear: Gen[Long] =
    Gen.oneOf(
      Gen.choose(Long.MinValue, Long.MaxValue),
      Gen.choose(-10_000_002L, 1_000_002L),
      Gen.oneOf(0L, -10_000_001L, -10_000_000L, 1_000_000L, 1_000_001L)
    )

  private val period: Gen[Period] =
    for
      a <- historical
      b <- historical
    yield Period
      .from(
        start = AstronomicalYear.fromHistorical(min(a, b)).get,
        end = AstronomicalYear.fromHistorical(max(a, b)).get
      )
      .get

  private val spans: Gen[YearSpan] =
    Gen
      .oneOf(Gen.choose(-11_000_000L, 11_000_000L), Gen.choose(-3_000L, 3_000L))
      .map(span => YearSpan.of(span).get)

  private def holds(property: Prop): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(2_000), property)
    assert(result.passed, result.status.toString)

  test("a historical year round-trips through the astronomical numbering"):
    holds(Prop.forAll(historical) { year =>
      val astronomical = AstronomicalYear.fromHistorical(year)
      astronomical.isDefined && AstronomicalYear.toHistorical(astronomical.get) == year
    })

  test("year 0 and years beyond the bounds are refused, every other year accepted"):
    holds(Prop.forAll(anyYear) { year =>
      AstronomicalYear.fromHistorical(year).isDefined == (year != 0L && year >= -10_000_000L && year <= 1_000_000L)
    })

  test("1 BCE is followed by 1 CE"):
    val bce = AstronomicalYear.fromHistorical(-1L).get
    val ce = AstronomicalYear.fromHistorical(1L).get
    assertEquals(ce.value - bce.value, 1L)

  test("a period round-trips through its int8range encoding, upper bound exclusive"):
    holds(Prop.forAll(period) { p =>
      val range = Int8Range.encode(p)
      Int8Range.roundTrips(p) &&
      range.lower == AstronomicalYear.toHistorical(p.start) &&
      range.upper - 1L == AstronomicalYear.toHistorical(p.end)
    })

  test("a stored range decodes only when it is non-empty and within the bounds"):
    holds(Prop.forAll(anyYear, anyYear) { (lower, upper) =>
      val stored = Int8Range.stored(lower = lower, upper = upper)
      stored.isDefined == (lower < upper) &&
      (stored.isEmpty || Int8Range.decode(stored.get).isEmpty ||
        AstronomicalYear.isHistorical(lower) && AstronomicalYear.isHistorical(upper - 1L))
    })

  test("the intersection lies within both periods and exists exactly when they overlap"):
    holds(Prop.forAll(period, period) { (a, b) =>
      val both = Period.intersection(a = a, b = b)
      both.isDefined == Period.overlaps(a = a, b = b) &&
      (both.isEmpty || Period.contains(a, both.get.start) && Period.contains(b, both.get.end))
    })

  test("the span covers both periods"):
    holds(Prop.forAll(period, period) { (a, b) =>
      val span = Period.span(a = a, b = b)
      span.start.value <= min(a.start.value, b.start.value) &&
      span.end.value >= max(a.end.value, b.end.value)
    })

  test("a shifted period keeps its length, and shifting back restores it"):
    holds(Prop.forAll(period, spans) { (p, span) =>
      val shifted = Period.shift(period = p, span = span)
      val inBounds = p.start.value + span.years >= -9_999_999L && p.end.value + span.years <= 1_000_000L
      shifted.isDefined == inBounds &&
      (shifted.isEmpty || {
        val back = Period.shift(period = shifted.get, span = YearSpan.of(-span.years).get)
        shifted.get.end.value - shifted.get.start.value == p.end.value - p.start.value &&
        back.isDefined && back.get.start.value == p.start.value && back.get.end.value == p.end.value
      })
    })

  test("a span reaches from the earliest year to the latest, and no further"):
    assert(YearSpan.of(AstronomicalYear.Latest - AstronomicalYear.Earliest).isDefined)
    assert(YearSpan.of(AstronomicalYear.Earliest - AstronomicalYear.Latest).isDefined)
    assert(YearSpan.of(11_000_001L).isEmpty)
    assert(YearSpan.of(-11_000_001L).isEmpty)

  test("the earliest year round-trips and a shift beyond it is refused"):
    val earliest = AstronomicalYear.fromHistorical(-10_000_000L).get
    val latest = AstronomicalYear.fromHistorical(1_000_000L).get
    assertEquals(AstronomicalYear.toHistorical(earliest), -10_000_000L)
    assertEquals(earliest.value, -9_999_999L)
    assert(AstronomicalYear.fromHistorical(-10_000_001L).isEmpty)
    assert(AstronomicalYear.shift(year = earliest, span = YearSpan.of(-1L).get).isEmpty)
    val point = Period.from(start = latest, end = latest).get
    val shifted = Period.shift(period = point, span = YearSpan.of(-10_999_999L).get).get
    assertEquals(shifted.start, earliest)
    assertEquals(shifted.end, earliest)
    assert(Period.shift(period = point, span = YearSpan.of(-11_000_000L).get).isEmpty)

  test("the Zanclean flood's stored years decode and round-trip"):
    val stored = Int8Range.stored(lower = -5_340_001L, upper = -5_310_001L).get
    val decoded = Int8Range.decode(stored).get
    assertEquals(AstronomicalYear.toHistorical(decoded.start), -5_340_001L)
    assertEquals(AstronomicalYear.toHistorical(decoded.end), -5_310_002L)
    assertEquals(Int8Range.encode(decoded), stored)

  test("the earliest Pleistocene source on master, 2,800,000 BCE, is a historical year"):
    assert(AstronomicalYear.isHistorical(-2_800_000L))
    assert(!AstronomicalYear.isHistorical(-10_000_001L))
