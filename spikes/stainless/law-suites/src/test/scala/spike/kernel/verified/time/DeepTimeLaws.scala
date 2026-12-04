package spike.kernel.verified.time

import munit.ScalaCheckSuite
import org.scalacheck.{Gen, Prop}

class DeepTimeLaws extends ScalaCheckSuite:
  private val historical: Gen[Long] =
    Gen.oneOf(Gen.choose(-1_000_000L, -1L), Gen.choose(1L, 1_000_000L), Gen.oneOf(-1L, 1L, -1_000_000L, 1_000_000L))

  private val anyLong: Gen[Long] = Gen.oneOf(Gen.choose(Long.MinValue, Long.MaxValue), Gen.choose(-1_000_002L, 1_000_002L))

  property("a historical year round-trips through the astronomical numbering"):
    Prop.forAll(historical): year =>
      val astronomical = AstronomicalYear.fromHistorical(year)
      astronomical.isDefined && AstronomicalYear.toHistorical(astronomical.get) == year

  property("year 0 and years beyond the bounds are refused"):
    Prop.forAll(anyLong): year =>
      AstronomicalYear.fromHistorical(year).isDefined == AstronomicalYear.isHistorical(year)

  property("a period round-trips through its int8range encoding"):
    Prop.forAll(historical, historical): (a, b) =>
      val start = AstronomicalYear.fromHistorical(math.min(a, b)).get
      val end = AstronomicalYear.fromHistorical(math.max(a, b)).get
      val period = Period.from(start, end).get
      Int8Range.roundTrips(period) && Int8Range.encode(period).upper - 1L == math.max(a, b)
