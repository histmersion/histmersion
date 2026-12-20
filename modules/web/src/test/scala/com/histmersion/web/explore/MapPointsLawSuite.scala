package com.histmersion
package web.explore

import web.kernel.map.{JsValue, Position}

import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

final class MapPointsLawSuite extends FunSuite:
  private def holds(property: Prop): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(300), property)
    assert(result.passed, result.status.toString)

  private val year = Gen.choose(-10000L, 3000L)
  private def span(from: Long, to: Long): Regions =
    Regions(from = Regions.Signed.year(from.toDouble), to = Regions.Signed.year(to.toDouble))
  private def point(kind: PointLayers.Kind, start: Option[Long], end: Option[Long]): MapPoints =
    MapPoints(
      kind,
      Position.degrees(latitude = 40, longitude = 20),
      JsValue.record(
        "periodStart" -> start.fold(JsValue.Absent)(year => JsValue.Number(year.toDouble)),
        "periodEnd" -> end.fold(JsValue.Absent)(year => JsValue.Number(year.toDouble))
      )
    )

  test("every point in a period view has a valid date overlapping that period, for every layer"):
    holds(Prop.forAll(year, year, Gen.option(year), Gen.option(year), Gen.oneOf(PointLayers.Kind.values.toVector)) {
      (from, to, start, end, kind) =>
        val period = span(from = from.min(to), to = from.max(to))
        val feature = point(kind, start = start, end = end)
        feature.dated(period) == start.zip(end).exists((lo, hi) => lo <= hi && lo <= from.max(to) && hi >= from.min(to))
    })

  test("undated sites and events are hidden even when the layer is on"):
    PointLayers.Kind.values.foreach { kind =>
      assert(!point(kind, start = None, end = None).dated(span(from = -100, to = 100)))
      assert(!point(kind, start = Some(0), end = None).dated(span(from = -100, to = 100)))
    }

  test("event outer dates are read and imprecise events never appear"):
    val properties = JsValue.record("notBefore" -> JsValue.Number(-20), "notAfter" -> JsValue.Number(20))
    assert(MapPoints.dated(properties, span(from = 0, to = 0)))
    assert(!MapPoints.dated(properties.updated("precision", JsValue.Text("imprecise")), span(from = 0, to = 0)))

  test("dense tile cells must have dated members, no undated count, and overlap the view"):
    val cell = JsValue.record(
      "n" -> JsValue.Number(100),
      "lo" -> JsValue.Number(-50),
      "hi" -> JsValue.Number(50),
      "u" -> JsValue.Number(0)
    )
    assert(MapPoints.dated(cell, span(from = 0, to = 20)))
    assert(!MapPoints.dated(cell.updated("u", JsValue.Number(1)), span(from = 0, to = 20)))
    assert(!MapPoints.dated(cell, span(from = 51, to = 100)))
    assert(!MapPoints.dated(cell.updated("hi", JsValue.Absent), span(from = 0, to = 20)))

  test("selection is idempotent and removes repeated tile copies without losing point kinds"):
    val all = PointLayers(PointLayers.Kind.values.toSet -- PointLayers.Kind.values.toSet, Map.empty)
    val points = PointLayers.Kind.values.toVector.map(point(_, start = Some(-20), end = Some(20)))
    val chosen = MapPoints.selected(points ++ points, all, span(from = 0, to = 10))
    assertEquals(chosen.size, 4)
    assertEquals(MapPoints.selected(chosen, all, span(from = 0, to = 10)), chosen)

  test("the legend counts what is drawn, including weighted cells, and sums to the total"):
    holds(Prop.forAll(Gen.listOf(Gen.zip(Gen.oneOf(PointLayers.Kind.values.toVector), Gen.choose(1, 100)))) { rows =>
      val points = rows.toVector.map { (kind, count) =>
        val original = point(kind, start = Some(-20), end = Some(20))
        MapPoints(kind, original.at, original.properties.updated("n", JsValue.Number(count.toDouble)))
      }
      val counts = MapKey.counts(points)
      counts.values.map(_.number).sum == rows.map(_._2.toLong).sum &&
      PointLayers.Kind.values.forall(kind =>
        counts.get(kind).exists(_.number == rows.filter(_._1 == kind).map(_._2.toLong).sum)
      )
    })

  test("rendered features reject missing geometry and malformed coordinates"):
    assertEquals(MapPoints.rendered(PointLayers.Kind.Sites, JsValue.Absent), None)
    val original = point(PointLayers.Kind.Sites, start = Some(-20), end = Some(20))
    assertEquals(MapPoints.rendered(original.kind, original.feature).map(_.at), Some(original.at))
    assertEquals(
      MapPoints.rendered(
        original.kind,
        original.feature
          .updated("geometry", JsValue.record("coordinates" -> JsValue.listed(JsValue.Text("bad"), JsValue.Number(20))))
      ),
      None
    )

  test("non-finite and inverted date intervals are rejected"):
    assert(
      !MapPoints.dated(
        JsValue.record("periodStart" -> JsValue.Number(Double.NegativeInfinity), "periodEnd" -> JsValue.Number(20)),
        span(from = 0, to = 10)
      )
    )
    assert(!point(PointLayers.Kind.Sites, start = Some(20), end = Some(-20)).dated(span(from = -100, to = 100)))

  test("tile cells replace the untiled media feed, so pictures are never counted twice"):
    val media = point(PointLayers.Kind.Pictures, start = Some(-5), end = Some(5))
    val finding = point(PointLayers.Kind.Findings, start = Some(-5), end = Some(5))
    val cell = MapPoints(
      media.kind,
      media.at,
      JsValue.record(
        "n" -> JsValue.Number(100),
        "lo" -> JsValue.Number(-5),
        "hi" -> JsValue.Number(5),
        "u" -> JsValue.Number(0)
      )
    )
    val merged = MapPoints.merged(untiled = Vector(media, finding), tiled = Vector(cell))
    assertEquals(MapKey.counts(merged).get(PointLayers.Kind.Pictures).map(_.number), Some(100L))
    assertEquals(merged.filter(_.kind == PointLayers.Kind.Findings), Vector(finding))
    assertEquals(MapPoints.merged(untiled = Vector(media), tiled = Vector.empty), Vector(media))

  test("tile date bounds reach the same paint and hover properties as untiled records"):
    val original = point(PointLayers.Kind.Sites, start = None, end = None)
    val cell = original.feature.updated(
      "properties",
      JsValue.record(
        "n" -> JsValue.Number(100),
        "lo" -> JsValue.Number(-20),
        "hi" -> JsValue.Number(20),
        "u" -> JsValue.Number(0)
      )
    )
    val read = MapPoints.rendered(PointLayers.Kind.Sites, cell).getOrElse(fail("no cell"))
    assertEquals(read.feature.field("properties").field("periodStart").asNumber, Some(-20.0))
    assertEquals(read.feature.field("properties").field("periodEnd").asNumber, Some(20.0))
    assert(read.dated(span(from = 0, to = 10)))
