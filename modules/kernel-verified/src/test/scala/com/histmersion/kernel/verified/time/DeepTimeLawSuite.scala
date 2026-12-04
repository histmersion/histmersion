package com.histmersion.kernel.verified.time

import org.scalacheck.{Gen, Prop, Test}

class DeepTimeLawSuite extends munit.FunSuite:
  private val historical: Gen[Long] =
    Gen.oneOf(
      Gen.choose(-1_000_000L, -1L),
      Gen.choose(1L, 1_000_000L),
      Gen.oneOf(-1_000_000L, -1L, 1L, 1_000_000L)
    )

  private val anyYear: Gen[Long] =
    Gen.oneOf(Gen.choose(Long.MinValue, Long.MaxValue), Gen.choose(-1_000_002L, 1_000_002L), Gen.const(0L))

  private val period: Gen[Period] =
    for
      a <- historical
      b <- historical
    yield Period
      .from(
        AstronomicalYear.fromHistorical(math.min(a, b)).get,
        AstronomicalYear.fromHistorical(math.max(a, b)).get
      )
      .get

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
      AstronomicalYear.fromHistorical(year).isDefined == (year != 0L && year >= -1_000_000L && year <= 1_000_000L)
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
      val stored = Int8Range.stored(lower, upper)
      stored.isDefined == (lower < upper) &&
      (stored.isEmpty || Int8Range.decode(stored.get).isEmpty ||
        AstronomicalYear.isHistorical(lower) && AstronomicalYear.isHistorical(upper - 1L))
    })

  test("the intersection lies within both periods and exists exactly when they overlap"):
    holds(Prop.forAll(period, period) { (a, b) =>
      val both = Period.intersection(a, b)
      both.isDefined == Period.overlaps(a, b) &&
      (both.isEmpty || Period.contains(a, both.get.start) && Period.contains(b, both.get.end))
    })

  test("the span covers both periods"):
    holds(Prop.forAll(period, period) { (a, b) =>
      val span = Period.span(a, b)
      span.start.value <= math.min(a.start.value, b.start.value) &&
      span.end.value >= math.max(a.end.value, b.end.value)
    })
