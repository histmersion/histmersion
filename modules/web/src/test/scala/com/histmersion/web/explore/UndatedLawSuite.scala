package com.histmersion
package web.explore

import api.kernel.time.Year
import web.kernel.map.{JsValue, Position}

import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

final class UndatedLawSuite extends FunSuite:
  private def holds(property: Prop): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(300), property)
    assert(result.passed, result.status.toString)

  private val year = Gen.choose(-10000L, 3000L)
  private val span = Regions(from = Regions.Signed.year(-100), to = Regions.Signed.year(100))

  private def point(kind: PointLayers.Kind, start: Option[Long], end: Option[Long]): MapPoints =
    MapPoints(
      kind,
      Position.degrees(latitude = 40, longitude = 20),
      JsValue.record(
        "id" -> JsValue.Text(s"${kind.wire}-${start.fold("x")(_.toString)}-${end.fold("x")(_.toString)}"),
        "periodStart" -> start.fold(JsValue.Absent)(year => JsValue.Number(year.toDouble)),
        "periodEnd" -> end.fold(JsValue.Absent)(year => JsValue.Number(year.toDouble))
      )
    )

  private val asked: PointLayers =
    PointLayers(hidden = Set.empty, filters = Map.empty)
      .dating(PointLayers.Kind.Sites, PointLayers.Undated.Shown)
      .dating(PointLayers.Kind.Events, PointLayers.Undated.Shown)

  private val points: Gen[Vector[MapPoints]] = Gen
    .listOf(
      Gen.zip(Gen.oneOf(PointLayers.Kind.values.toVector), Gen.option(year), Gen.option(year)).map(point.tupled)
    )
    .map(_.toVector)

  test("a period view draws only what is dated within it, whatever was asked for the undated"):
    holds(Prop.forAll(points) { shown =>
      MapPoints.selected(shown, asked, span, PointLayers.View.Period).forall(_.dated(span))
    })

  test("outside a period, asking for the undated adds the sites and events of no known date, and only them"):
    holds(Prop.forAll(points) { shown =>
      val chosen = MapPoints.selected(shown, asked, span, PointLayers.View.Timeless)
      chosen.forall(point =>
        point.dated(span) || point.kind == PointLayers.Kind.Findings ||
          (point.kind.undatable && MapPoints.undated(point.properties))
      ) &&
      shown.filter(_.kind == PointLayers.Kind.Findings).forall(point => chosen.exists(_.key == point.key)) &&
      shown
        .filter(point => point.kind.undatable && MapPoints.undated(point.properties))
        .forall(point => chosen.exists(_.key == point.key))
    })
    val notAsked = PointLayers(hidden = Set.empty, filters = Map.empty)
    val undatedSite = point(PointLayers.Kind.Sites, start = None, end = None)
    assertEquals(MapPoints.selected(Vector(undatedSite), notAsked, span, PointLayers.View.Timeless), Vector.empty)

  test("only sites and events can show the undated; a hidden layer shows none"):
    val findings = PointLayers.defaults.dating(PointLayers.Kind.Findings, PointLayers.Undated.Shown)
    assertEquals(findings.undated, Set.empty)
    assert(
      !PointLayers.defaults
        .dating(PointLayers.Kind.Sites, PointLayers.Undated.Shown)
        .undatedShown(PointLayers.Kind.Sites, PointLayers.View.Timeless)
    )
    assert(asked.undatedShown(PointLayers.Kind.Sites, PointLayers.View.Timeless))
    assert(!asked.undatedShown(PointLayers.Kind.Sites, PointLayers.View.Period))

  test("a chosen year makes a period view; no year at all is timeless"):
    assertEquals(PointLayers.View.of(Filter.none), PointLayers.View.Timeless)
    assertEquals(PointLayers.View.of(Filter.none.during(start = Some(Year(-50L)), end = None)), PointLayers.View.Period)
    assertEquals(PointLayers.View.of(Filter.none.during(start = None, end = Some(Year(50L)))), PointLayers.View.Period)

  test("the site tiles ask the server for the undated exactly when they are shown"):
    def template(view: PointLayers.View): String =
      PointTiles.template(PointLayers.Kind.Sites, span, asked, view).getOrElse(fail("no template"))
    assert(template(PointLayers.View.Timeless).contains("undated=true"))
    assert(!template(PointLayers.View.Period).contains("undated=true"))
    assert(
      !PointTiles
        .template(PointLayers.Kind.Pictures, span, asked, PointLayers.View.Timeless)
        .exists(_.contains("undated"))
    )

  test("the choice travels in the address under master's names"):
    val entries = PointLayers.entries(asked)
    assert(entries.exists(entry => entry.key == "sitesUndated" && entry.text == "true"))
    assert(entries.exists(entry => entry.key == "eventsUndated" && entry.text == "true"))
    assertEquals(PointLayers.read(entries), asked)
