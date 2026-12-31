package com.histmersion
package web.explore

import api.catalogue.events.Event
import api.catalogue.places.Place
import api.library.Citekey
import web.kernel.map.{JsValue, Position}

import munit.FunSuite

final class PickSuite extends FunSuite:
  private val here = Position.degrees(latitude = 37.0, longitude = 22.7)

  private def finding(citekey: String, claim: String, start: Double, end: Double): MapPoints =
    MapPoints(
      PointLayers.Kind.Findings,
      here,
      JsValue.record(
        "id" -> JsValue.Text(s"$citekey:$claim"),
        "citekey" -> JsValue.Text(citekey),
        "label" -> JsValue.Text(s"The title of $citekey"),
        "claim" -> JsValue.Text(claim),
        "periodStart" -> JsValue.Number(start),
        "periodEnd" -> JsValue.Number(end)
      )
    )

  private val site = MapPoints(
    PointLayers.Kind.Sites,
    here,
    JsValue.record("id" -> JsValue.Text("pleiades:570406"), "label" -> JsValue.Text("Mycenae"))
  )
  private val event = MapPoints(
    PointLayers.Kind.Events,
    here,
    JsValue.record("id" -> JsValue.Text("sack-of-mycenae"), "label" -> JsValue.Text("Sack"))
  )

  test("a bubble's findings are listed by source, the source with most findings first, with their years"):
    val members = Vector(
      finding(citekey = "wace1949", claim = "walls", start = -1350, end = -1250),
      finding(citekey = "cline2014", claim = "fire", start = -1200, end = -1180),
      finding(citekey = "cline2014", claim = "abandoned", start = -1190, end = -1100),
      site
    )
    val sources = Pick.sources(members)
    assertEquals(sources.map(_.citekey), Vector(Citekey("cline2014"), Citekey("wace1949")))
    assertEquals(sources.head.meta, "2 findings · 1200 BCE–1100 BCE")
    assertEquals(sources.last.meta, "1 finding · 1350 BCE–1250 BCE")
    val pick = Pick(title = "t", members = members)
    assertEquals(pick.others, Vector(site))
    assertEquals(Pick.summary(members), "3 findings, 1 site")

  test("a bubble is listed while it holds a page of single points at most; a counted cell zooms in"):
    val few = Vector(site, event)
    assert(Pick.listable(few, most = 20))
    assert(!Pick.listable(few, most = 1))
    val cell = MapPoints(PointLayers.Kind.Sites, here, JsValue.record("n" -> JsValue.Number(12)))
    assert(!Pick.listable(Vector(site, cell), most = 20))

  test("a claim is clipped to its length on a word, with an ellipsis"):
    assertEquals(Pick.clipped("  short\n claim ", 140), "short claim")
    assertEquals(Pick.clipped("abcdefghij", 4), "abcd…")

  test("a site's marker names its place and an event's its event; nothing else does"):
    assertEquals(PointPanel.place(site), Some(Place.Id("pleiades:570406")))
    assertEquals(PointPanel.place(event), None)
    assertEquals(PointPanel.event(event), Some(Event.Id("sack-of-mycenae")))
    assertEquals(PointPanel.event(site), None)
