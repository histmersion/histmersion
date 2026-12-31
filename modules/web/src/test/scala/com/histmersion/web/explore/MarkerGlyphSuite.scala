package com.histmersion
package web.explore

import web.kernel.map.{JsValue, Viewport}

import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

final class MarkerGlyphSuite extends FunSuite:
  private def holds(property: Prop): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(300), property)
    assert(result.passed, result.status.toString)

  test("a source's marker shows its kind's glyph, as master's map does; an unknown kind shows the mark"):
    assertEquals(MarkerGlyph.sourceKind(Some("book")), MarkerGlyph.Book)
    assertEquals(MarkerGlyph.sourceKind(Some("chapter")), MarkerGlyph.BookOpen)
    assertEquals(MarkerGlyph.sourceKind(Some("paper")), MarkerGlyph.FileText)
    assertEquals(MarkerGlyph.sourceKind(Some("thesis")), MarkerGlyph.GraduationCap)
    assertEquals(MarkerGlyph.sourceKind(Some("dataset")), MarkerGlyph.Database)
    assertEquals(MarkerGlyph.sourceKind(Some("pamphlet")), MarkerGlyph.Unknown)
    assertEquals(MarkerGlyph.sourceKind(None), MarkerGlyph.Unknown)
    val paper = JsValue.record("sourceKind" -> JsValue.Text("paper"))
    assertEquals(MarkerGlyph.of(PointLayers.Kind.Findings, paper), MarkerGlyph.FileText)
    assertEquals(MarkerGlyph.of(PointLayers.Kind.Events, paper), MarkerGlyph.CircleDot)
    assertEquals(MarkerGlyph.of(PointLayers.Kind.Pictures, paper), MarkerGlyph.Image)
    assertEquals(MarkerGlyph.of(PointLayers.Kind.Sites, paper), MarkerGlyph.Unknown)

  test("a site's marker shows its type's icon and an event's its kind's, as master's map does"):
    assertEquals(
      MarkerGlyph.of(PointLayers.Kind.Sites, JsValue.record("siteType" -> JsValue.Text("fortification"))),
      MarkerGlyph.Castle
    )
    assertEquals(
      MarkerGlyph.of(PointLayers.Kind.Sites, JsValue.record("siteType" -> JsValue.Text("sanctuary"))),
      MarkerGlyph.Landmark
    )
    assertEquals(
      MarkerGlyph.of(PointLayers.Kind.Events, JsValue.record("kind" -> JsValue.Text("battle"))),
      MarkerGlyph.Swords
    )
    assertEquals(
      MarkerGlyph.of(PointLayers.Kind.Events, JsValue.record("kind" -> JsValue.Text("Volcanic eruption"))),
      MarkerGlyph.Mountain
    )
    assertEquals(EventKind.of(Some("byzantine_era")), EventKind.Era)
    assertEquals(EventKind.of(Some("coronation")), EventKind.Other)
    assertEquals(EventKind.values.map(_.wire).distinct.length, EventKind.values.length)
    assertEquals(SiteKind.values.map(_.glyph).count(_ == MarkerGlyph.Unknown), 0)

  test("a picture is a landscape print, wider than tall"):
    val corners = PointCloud.print(10.0)
    val width = corners.map(_._1).max - corners.map(_._1).min
    val height = corners.map(_._2).max - corners.map(_._2).min
    assert(width > height, s"$width x $height")

  test("every glyph has a name of its own and at least one path"):
    assertEquals(MarkerGlyph.values.map(_.name).distinct.length, MarkerGlyph.values.length)
    assert(MarkerGlyph.values.forall(_.paths.nonEmpty))

  test("a bubble grows with its count and is never smaller than a single marker"):
    val marker = Viewport.Pixels.of(13.0)
    holds(Prop.forAll(Gen.choose(2, 5000), Gen.choose(2, 5000)) { (one, other) =>
      def counted(number: Int): MapPoints.Count =
        Filter.present[MapPoints.Count](number.toString).getOrElse(MapPoints.Count.zero)
      val small = PointCloud.bubbleRadius(marker, counted(one.min(other)))
      val large = PointCloud.bubbleRadius(marker, counted(one.max(other)))
      small.inPixels <= large.inPixels && small.inPixels >= marker.inPixels
    })
