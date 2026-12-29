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
    assertEquals(MarkerGlyph.of(PointLayers.Kind.Events, paper), MarkerGlyph.Event)
    assertEquals(MarkerGlyph.of(PointLayers.Kind.Pictures, paper), MarkerGlyph.Picture)
    assertEquals(MarkerGlyph.of(PointLayers.Kind.Sites, paper), MarkerGlyph.Site)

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
