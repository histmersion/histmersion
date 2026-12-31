package com.histmersion
package web.explore

import web.kernel.map.JsValue

import munit.FunSuite

final class MapKeySuite extends FunSuite:
  private val allOn = PointLayers(hidden = Set.empty, filters = Map.empty)

  test("the key always explains the shapes and the findings' source kinds, then the icons of the layers on"):
    assertEquals(MapKey.groups(PointLayers.defaults).map(_.title), Vector("shapes", "findings, by source"))
    assertEquals(
      MapKey.groups(allOn).map(_.title),
      Vector("shapes", "findings, by source", "natural events", "human events", "", "sites")
    )
    assertEquals(
      MapKey.groups(PointLayers.defaults.toggle(PointLayers.Kind.Sites)).map(_.title),
      Vector("shapes", "findings, by source", "sites")
    )

  test("each source kind in the key wears the glyph its markers wear"):
    MapKey.sourceKinds.entries.foreach { entry =>
      val kind = if entry.label == "source of unknown kind" then "unknown" else entry.label
      assertEquals(entry.glyph, Some(MarkerGlyph.sourceKind(Some(kind))))
    }

  test("the key names every site type once, and the shapes once each"):
    val sites = MapKey.sites.entries.map(_.label)
    assertEquals(sites.distinct, sites)
    assertEquals(sites.size, SiteKind.values.length + 1)
    assertEquals(MapKey.shapes.entries.map(_.badge).distinct.size, MapKey.shapes.entries.size)

  test("each site type and event kind in the key wears the icon its markers wear"):
    assertEquals(MapKey.sites.entries.flatMap(_.glyph).distinct.size, SiteKind.values.length + 1)
    val kinds = MapKey.events.flatMap(_.entries).flatMap(entry => EventKind.values.find(_.label == entry.label))
    assertEquals(kinds, EventKind.values.toVector)
    kinds.foreach(kind =>
      assertEquals(
        MarkerGlyph.of(PointLayers.Kind.Events, JsValue.record("kind" -> JsValue.Text(kind.wire))),
        kind.glyph
      )
    )

  test("the undated entry shows only outside a period and only while sites or events of no known date are asked for"):
    val asked = allOn.dating(PointLayers.Kind.Sites, PointLayers.Undated.Shown)
    assert(MapKey.undatedShown(asked, PointLayers.View.Timeless))
    assert(!MapKey.undatedShown(asked, PointLayers.View.Period))
    assert(!MapKey.undatedShown(allOn, PointLayers.View.Timeless))

  test("the certainty scale runs from high to contested"):
    assertEquals(
      MapKey.levels.map((level, _) => Certainty.Stated(level).rank),
      MapKey.levels.map((level, _) => Certainty.Stated(level).rank).sorted.reverse
    )
