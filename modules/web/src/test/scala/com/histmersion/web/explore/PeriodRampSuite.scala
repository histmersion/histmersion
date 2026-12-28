package com.histmersion
package web.explore

import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

final class PeriodRampSuite extends FunSuite:
  private def holds(property: Prop): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(300), property)
    assert(result.passed, result.status.toString)

  private val stops: Vector[PeriodRamp.Stop] = Vector(
    PeriodRamp.Stop(red = 68, green = 1, blue = 84),
    PeriodRamp.Stop(red = 59, green = 82, blue = 139),
    PeriodRamp.Stop(red = 33, green = 145, blue = 140),
    PeriodRamp.Stop(red = 94, green = 201, blue = 98),
    PeriodRamp.Stop(red = 253, green = 231, blue = 37)
  )
  private val viridis = PeriodRamp(stops)

  private def of(stop: PeriodRamp.Stop): Option[PeriodRamp.Colour] =
    Some(PeriodRamp.Colour.rgb(red = stop.red, green = stop.green, blue = stop.blue))

  private val channel: Gen[Int] = Gen.choose(0, 255)

  test("a stop reads back from the rgb() the ramp writes and from its hex form"):
    holds(Prop.forAll(channel, channel, channel) { (red, green, blue) =>
      val stop = PeriodRamp.Stop(red = red, green = green, blue = blue)
      val hex = f"#$red%02x$green%02x$blue%02x"
      PeriodRamp.Stop.read(of(stop).fold("")(_.toString)) == Some(stop) && PeriodRamp.Stop.read(hex) == Some(stop)
    })
    assertEquals(PeriodRamp.Stop.read("var(--x)"), None)

  test("the ramp's ends are its first and last stops, and its quarters are the stops between"):
    assertEquals(viridis.at(0.0), of(stops(0)))
    assertEquals(viridis.at(0.25), of(stops(1)))
    assertEquals(viridis.at(0.5), of(stops(2)))
    assertEquals(viridis.at(0.75), of(stops(3)))
    assertEquals(viridis.at(1.0), of(stops(4)))

  test("positions outside [0, 1] take the nearest end; an empty ramp has no colour"):
    holds(Prop.forAll(Gen.choose(-5.0, 0.0), Gen.choose(1.0, 5.0)) { (below, above) =>
      viridis.at(below) == viridis.at(0.0) && viridis.at(above) == viridis.at(1.0)
    })
    assertEquals(PeriodRamp(Vector.empty).at(0.3), None)

  test("a year's place within a span picks its colour; a span of one year sits in the middle"):
    assertEquals(viridis.between(position = -500.0, first = -3500.0, last = -500.0), viridis.at(1.0))
    assertEquals(viridis.between(position = 10.0, first = 10.0, last = 10.0), viridis.at(0.5))

  test("between two stops every channel lies between the two stops' channels"):
    holds(Prop.forAll(Gen.choose(0.0, 1.0)) { position =>
      val read = viridis.at(position).flatMap(colour => PeriodRamp.Stop.read(colour.toString))
      val below = stops((position * 4).toInt.min(3))
      val above = stops(((position * 4).toInt + 1).min(4))
      read.exists { stop =>
        def within(channel: PeriodRamp.Stop => Int): Boolean =
          channel(stop) >= channel(below).min(channel(above)) && channel(stop) <= channel(below).max(channel(above))
        within(_.red) && within(_.green) && within(_.blue)
      }
    })
