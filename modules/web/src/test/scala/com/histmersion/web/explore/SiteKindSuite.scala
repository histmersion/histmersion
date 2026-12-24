package com.histmersion
package web.explore

import web.kernel.map.JsValue

import munit.FunSuite

final class SiteKindSuite extends FunSuite:
  test("every site type reads back from the word the tiles carry, and the words are distinct"):
    SiteKind.values.foreach(kind => assertEquals(SiteKind.read(kind.word), Some(kind)))
    assertEquals(SiteKind.values.map(_.wire).distinct.length, SiteKind.values.length)

  test("a known type is labelled with its mark and words; an unknown one keeps its own word"):
    assertEquals(SiteKind.label(SiteKind.Port.word), "⚓ port, harbour")
    assertEquals(SiteKind.label(PointLayers.Word("nymphaeum")), "nymphaeum")

  test("the site menu labels its types and the other menus keep their words"):
    assertEquals(PointPanel.optionLabel(PointLayers.Field.SiteType, SiteKind.Burial.word), "△ burial, tomb")
    assertEquals(PointPanel.optionLabel(PointLayers.Field.EventTier, PointLayers.Word("attested")), "attested")

  test("a site's hover card names its type first"):
    val note = MapPoints.hover(JsValue.record("siteType" -> JsValue.Text("port"), "kind" -> JsValue.Text("site")))
    assert(note.startsWith("⚓ port, harbour"), note)
