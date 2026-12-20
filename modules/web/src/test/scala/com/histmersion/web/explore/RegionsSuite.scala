package com.histmersion
package web.explore

import api.kernel.style.Token
import api.kernel.time.Year
import web.kernel.map.{Hovered, JsValue, MapColour, Viewport}

import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}
import org.scalajs.dom.document

final class RegionsSuite extends FunSuite:
  private def holds(property: Prop): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(300), property)
    assert(result.passed, result.status.toString)

  private val year: Gen[Long] = Gen.choose(-3000L, 2000L)

  private def feature(start: Option[Long], end: Option[Long]): JsValue =
    JsValue.record(
      "label" -> JsValue.Text("Rome"),
      "kind" -> JsValue.Text("polity"),
      "periodStart" -> start.fold(JsValue.Absent)(signed => JsValue.Number(signed.toDouble)),
      "periodEnd" -> end.fold(JsValue.Absent)(signed => JsValue.Number(signed.toDouble))
    )

  private def regions(from: Long, to: Long): Regions =
    Regions(from = Regions.Signed.year(from.toDouble), to = Regions.Signed.year(to.toDouble))

  test("a time view shows a region only through a period that meets the view's span"):
    holds(Prop.forAll(year, year, Gen.option(year), Gen.option(year)) { (one, other, start, end) =>
      val view = regions(from = one.min(other), to = one.max(other))
      val shown = view.dated(feature(start = start, end = end))
      val meets = start.zip(end).exists((first, last) => first <= one.max(other) && last >= one.min(other))
      shown == meets
    })

  test("an undated region is never shown in a time view"):
    holds(Prop.forAll(year, year) { (one, other) =>
      val view = regions(from = one.min(other), to = one.max(other))
      !view.dated(feature(start = None, end = None)) && !view.dated(feature(start = Some(one), end = None)) &&
      !view.dated(feature(start = None, end = Some(one)))
    })

  test("the map's filter asks for both dates and bounds them by the span"):
    val view = regions(from = -500, to = 100)
    assertEquals(
      view.filter,
      JsValue.listed(
        JsValue.Text("all"),
        JsValue.listed(JsValue.Text("has"), JsValue.Text("periodStart")),
        JsValue.listed(JsValue.Text("has"), JsValue.Text("periodEnd")),
        JsValue.listed(JsValue.Text("<="), get("periodStart"), JsValue.Number(100)),
        JsValue.listed(JsValue.Text(">="), get("periodEnd"), JsValue.Number(-500))
      )
    )
    val layers = view.layers(
      Vector.empty,
      ink = MapColour.of(Token.Ink, document.body),
      halo = MapColour.of(Token.Surface, document.body)
    )
    assertEquals(layers.map(_.field("filter")), Vector.fill(3)(view.filter))
    assertEquals(layers.map(_.field("source").asText), Vector.fill(3)(Some(Regions.source.name)))

  test("the hover card names the first dated region under the pointer, with its period"):
    val view = regions(from = -500, to = 100)
    val hovered = Hovered(
      features = Vector(feature(start = None, end = None), feature(start = Some(-27), end = Some(476))),
      x = Viewport.Pixels.of(10.0),
      y = Viewport.Pixels.of(20.0)
    )
    assertEquals(
      HoverCard.of(hovered, view),
      Some(
        HoverCard(
          title = "Rome",
          note = s"polity · ${Year.span(start = Some(Regions.Signed.year(-27)), end = Some(Regions.Signed.year(476)))}",
          x = Viewport.Pixels.of(10.0),
          y = Viewport.Pixels.of(20.0)
        )
      )
    )
    val undated =
      Hovered(Vector(feature(start = None, end = None)), x = Viewport.Pixels.of(0.0), y = Viewport.Pixels.of(0.0))
    assertEquals(HoverCard.of(undated, view), None)

  private def get(name: String): JsValue = JsValue.listed(JsValue.Text("get"), JsValue.Text(name))
