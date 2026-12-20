package com.histmersion
package domain.library.verified.histogram

import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

final class BinsLawSuite extends FunSuite:
  private def years: Gen[BigInt] =
    Gen
      .oneOf(Gen.choose(-10_000_000L, 1_000_000L), Gen.choose(-3_000L, 3_000L), Gen.oneOf(-1L, 1L))
      .map(year => BigInt(if year == 0L then 1L else year))
  private def widths: Gen[BigInt] =
    Gen.oneOf(Gen.choose(1L, 7_000L), Gen.oneOf(1L, 10L, 100L, 1_000L, 5_000L)).map(BigInt(_))
  private def spans: Gen[BigInt] = Gen.choose(-20_000L, 20_000L).map(BigInt(_))

  private def bins: Gen[Bins] =
    for
      from <- years
      length <- spans
      width <- widths
    yield Bins.of(from = from, to = if from + length == 0 then BigInt(1) else from + length, width = width).get

  private def holds(property: Prop): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(5_000), property)
    assert(result.passed, result.status.toString)

  private def masterFirst(lowest: BigInt, width: BigInt): BigInt =
    (lowest / width - (if lowest % width < 0 then 1 else 0)) * width

  test("the bins start on a multiple of the width at or before the range, as master's floorDiv"):
    holds(Prop.forAll(bins) { made =>
      Bins.first(made) == masterFirst(lowest = made.lowest, width = made.width) && Bins.first(made) <= made.lowest &&
      made.lowest <= Bins.end(made, BigInt(0))
    })

  test("the bins follow one another without a gap and the last holds the range's end"):
    holds(Prop.forAll(bins, Gen.choose(0L, 50L)) { (made, step) =>
      val index = BigInt(step)
      val last = Bins.count(made) - 1
      (if Bins.end(made, index) == -1 then BigInt(1) else Bins.end(made, index) + 1) == Bins.start(made, index + 1) &&
      Bins.start(made, last) <= made.highest && made.highest <= Bins.end(made, last)
    })

  test("every year of the range is in exactly one bin, and that bin is among the counted ones"):
    holds(Prop.forAll(bins, Gen.choose(0.0, 1.0), Gen.choose(-3L, 3L)) { (made, at, other) =>
      val chosen = made.lowest + BigInt(((made.highest - made.lowest).toDouble * at).toLong)
      val year = if chosen == 0 then BigInt(1) else chosen
      val index = Bins.index(made, year)
      0 <= index && index < Bins.count(made) && Bins.holds(made, index = index, year = year) &&
      (other == 0 || !Bins.holds(made, index = index + other, year = year))
    })

  test("a year outside the range has no bin"):
    holds(Prop.forAll(bins, Gen.choose(1L, 10_000L)) { (made, past) =>
      Bins.index(made, made.lowest - past) == -1 && Bins.index(made, made.highest + past) == -1
    })

  test("the chosen widths are master's, and a finer width is finer until a decade"):
    holds(Prop.forAll(spans, widths) { (span, width) =>
      val distance = span.abs
      val expected =
        if distance >= 20_000 then 5_000 else if distance >= 5_000 then 1_000 else if distance >= 1_000 then 100 else 10
      Bins.widthFor(span) == expected && (width <= 10 || Bins.finer(width) < width) && Bins.finer(width) >= 10
    })

  test("examples: 1250 BCE to 1150 BCE by decades, and -150 to 50 by centuries"):
    val bronze = Bins.of(from = BigInt(-1150), to = BigInt(-1250), width = BigInt(10)).get
    assertEquals(Bins.count(bronze), BigInt(11))
    assertEquals(Bins.start(bronze, BigInt(0)), BigInt(-1250))
    assertEquals(Bins.end(bronze, BigInt(10)), BigInt(-1141))
    val turn = Bins.of(from = BigInt(-150), to = BigInt(50), width = BigInt(100)).get
    assertEquals(
      (0 until 3).map(i => (Bins.start(turn, BigInt(i)), Bins.end(turn, BigInt(i)))).toList,
      List(
        (BigInt(-200), BigInt(-101)),
        (BigInt(-100), BigInt(-1)),
        (BigInt(1), BigInt(99))
      )
    )
    assertEquals(Bins.count(turn), BigInt(3))
    assert(Bins.of(from = BigInt(0), to = BigInt(1), width = BigInt(0)).isEmpty)

  test("every boundary is historical, for any span, width and bin index"):
    holds(Prop.forAll(bins, Gen.choose(-30L, 30L)) { (made, step) =>
      val index = BigInt(step)
      Bins.start(made, index) != 0 && Bins.end(made, index) != 0 &&
      Bins.start(made, index) <= Bins.end(made, index) && Bins.index(made, BigInt(0)) == -1 &&
      !Bins.holds(made, index = index, year = BigInt(0))
    })

  test("one-year bins skip zero in their count, indices and boundaries"):
    val bins = Bins.spanning(from = BigInt(-2), to = BigInt(2), width = BigInt(1))
    assertEquals(Bins.count(bins), BigInt(4))
    assertEquals((0 until 4).map(i => Bins.start(bins, BigInt(i))).toVector, Vector(-2, -1, 1, 2).map(BigInt(_)))
    assertEquals(Bins.index(bins, BigInt(1)), BigInt(2))
    assertEquals(Bins.index(bins, BigInt(0)), BigInt(-1))

  test("zero endpoints are refused by of and spanning always produces historical endpoints"):
    assert(Bins.of(from = BigInt(0), to = BigInt(1), width = BigInt(1)).isEmpty)
    assert(Bins.of(from = BigInt(-1), to = BigInt(0), width = BigInt(1)).isEmpty)
    holds(Prop.forAll(years, widths) { (year, width) =>
      val bins = Bins.spanning(from = BigInt(0), to = year, width = width)
      bins.lowest != 0 && bins.highest != 0 && Bins.count(bins) >= 1
    })
