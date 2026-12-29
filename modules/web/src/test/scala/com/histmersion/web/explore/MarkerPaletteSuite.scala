package com.histmersion
package web.explore

import web.kernel.map.{JsValue, Position}

import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

import scala.math.abs

final class MarkerPaletteSuite extends FunSuite:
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
  private val ramp = PeriodRamp(stops)
  private val scan = PeriodRamp.Colour.of(PeriodRamp.Stop(red = 154, green = 163, blue = 178))
  private val map = PeriodRamp.Colour.of(PeriodRamp.Stop(red = 240, green = 192, blue = 64))
  private val palette = MarkerPalette(
    ramp,
    Regions(from = Regions.Signed.year(-3500), to = Regions.Signed.year(-500)),
    Map("scan" -> scan, "map" -> map, "default" -> scan)
  )

  private def point(kind: PointLayers.Kind, fields: (String, JsValue)*): MapPoints =
    MapPoints(kind, Position.degrees(latitude = 37, longitude = 35), JsValue.record(fields*))

  private def dated(kind: PointLayers.Kind, period: (Double, Double), more: (String, JsValue)*): MapPoints =
    point(kind, (Vector("periodStart" -> JsValue.Number(period._1), "periodEnd" -> JsValue.Number(period._2)) ++ more)*)

  private def high: (String, JsValue) = "confidence" -> JsValue.Text("high")

  private def of(stop: PeriodRamp.Stop): PeriodRamp.Colour = PeriodRamp.Colour.of(stop)

  test("a marker's colour is its period's midpoint on the ramp across the shown span, clamped at both ends"):
    assertEquals(palette.single(dated(PointLayers.Kind.Findings, (-3500, -3500), high)), of(stops(0)))
    assertEquals(palette.single(dated(PointLayers.Kind.Findings, (-3000, -1000), high)), of(stops(2)))
    assertEquals(palette.single(dated(PointLayers.Kind.Findings, (-500, -500), high)), of(stops(4)))
    assertEquals(palette.single(dated(PointLayers.Kind.Findings, (-2398051, -508051), high)), of(stops(0)))
    assertEquals(palette.single(dated(PointLayers.Kind.Events, (1900, 2000))), of(stops(4)))
    val eruption = MarkerPalette(
      ramp,
      Regions(from = Regions.Signed.year(-1700), to = Regions.Signed.year(-1500)),
      Map.empty
    ).position(-1615)
    assert(abs(eruption - 0.425) < 1e-9)

  test("an undated finding takes the ramp's oldest colour; an undated event or site its middle; a picture its kind's"):
    assertEquals(palette.single(point(PointLayers.Kind.Findings, high)), of(stops(0)))
    assertEquals(palette.single(point(PointLayers.Kind.Events)), of(stops(2)))
    assertEquals(palette.single(point(PointLayers.Kind.Sites)), of(stops(2)))
    assertEquals(palette.single(point(PointLayers.Kind.Pictures, "kind" -> JsValue.Text("map"))), map)
    assertEquals(palette.single(point(PointLayers.Kind.Pictures)), scan)
    assertEquals(palette.single(point(PointLayers.Kind.Pictures, "kind" -> JsValue.Text("drawing"))), scan)

  test("a finding's certainty greys its colour: high keeps it, an unstated one is grey, the rest lie between"):
    val stop = stops(2)
    assertEquals(Certainty.noSay.tinted(stop), stop)
    val unstated = Certainty.Unstated.tinted(stop)
    assert(unstated.red == unstated.green && unstated.green == unstated.blue)
    assertEquals(palette.single(dated(PointLayers.Kind.Findings, (-3000, -1000))), of(unstated))
    def spread(of: PeriodRamp.Stop): Int = Vector(of.red, of.green, of.blue).max - Vector(of.red, of.green, of.blue).min
    val levels = Vector("high", "medium", "low", "contested").map(word =>
      Certainty.read(JsValue.record("confidence" -> JsValue.Text(word))).tinted(stop)
    )
    assertEquals(levels.map(spread), levels.map(spread).sorted.reverse)

  test("the least certain member decides a bubble, and a finding that states nothing is less certain than high"):
    val channel = Gen.oneOf(Vector("high", "medium", "low", "contested"))
    holds(Prop.forAll(Gen.listOf(Gen.option(channel))) { words =>
      val all =
        words.map(word => Certainty.read(JsValue.record("confidence" -> word.fold(JsValue.Absent)(JsValue.Text(_)))))
      val least = Certainty.worst(all)
      all.forall(_.rank >= least.rank) && (all.isEmpty == (least == Certainty.noSay) || all.contains(least))
    })
    assert(Certainty.Unstated.rank < Certainty.noSay.rank)
    assert(Certainty.Unstated.rank > Certainty.read(JsValue.record("confidence" -> JsValue.Text("medium"))).rank)

  test("a bubble's ends are its oldest and newest midpoints; with none dated, the undated colour twice"):
    val members = Vector(
      dated(PointLayers.Kind.Findings, (-3500, -3500), high),
      dated(PointLayers.Kind.Events, (-2000, -2000)),
      dated(PointLayers.Kind.Findings, (-500, -500), high)
    )
    assertEquals(palette.ends(members), (of(stops(0)), of(stops(4))))
    assertEquals(palette.ends(Vector(point(PointLayers.Kind.Events))), (of(stops(0)), of(stops(0))))
    val cell = point(PointLayers.Kind.Sites, "n" -> JsValue.Number(4), "lo" -> JsValue.Number(-2000))
    assertEquals(palette.single(cell), of(stops(2)))
