package com.histmersion
package web.explore

import api.kernel.time.Year
import api.library.search.Search
import api.personal.{Note, Target}
import kernel.boundary.dom.DomValue
import web.kernel.map.{JsValue, MapSurface, Position, Viewport, Zoom}
import web.kernel.request.Loaded

import munit.FunSuite

final class MapMenuSuite extends FunSuite:
  private val pressed = MapSurface.Pressed(
    at = Position.degrees(latitude = 37.97, longitude = 383.5),
    x = Viewport.Pixels.of(10),
    y = Viewport.Pixels.of(20)
  )
  private val dated = Filter.none.during(start = Some(Year(-500L)), end = Some(Year(-300L)))

  test("a point is wrapped onto the world, its zoom kept to a tenth, and the period kept only for a note"):
    val spot = MapMenu.Here(pressed, Zoom.level(7.26), dated)
    assertEquals(spot.point.kind, Target.Kind.Point)
    assertEquals(spot.point.lon, Some(Target.Longitude(23.5)))
    assertEquals(spot.point.lat, Some(Target.Latitude(37.97)))
    assertEquals(spot.point.zoom, Some(Target.Zoom(7.3)))
    assertEquals((spot.point.from, spot.point.to), (Some(Year(-500L)), Some(Year(-300L))))
    assertEquals((spot.place.from, spot.place.to), (None, None))

  test("a view is named by its words and period, or plainly when it has neither"):
    assertEquals(MapMenu.viewTitle(Filter.none), Target.Title("Map view"))
    val named = dated.searching(Some(Search.Words("walls")))
    assertEquals(
      summon[DomValue[Target.Title]].write(MapMenu.viewTitle(named)),
      s"Map view: walls · ${Year.span(start = Some(Year(-500L)), end = Some(Year(-300L)))}"
    )

  test("locking and unlocking are each other's inverse and say what they did"):
    MapSurface.Hold.values.foreach(hold => assertEquals(hold.toggled.toggled, hold))
    assertEquals(MapMenu.holdLabel(MapSurface.Hold.Free), "Lock the map")
    assertEquals(MapMenu.holdLabel(MapSurface.Hold.Locked), "Unlock the map")
    assert(MapMenu.holdNotice(MapSurface.Hold.Locked).contains("locked"))

  test("only a finished answer is reported; waiting says nothing"):
    assertEquals(MapMenu.outcome(Loaded.Ready(()), "done"), Some("done"))
    assertEquals(MapMenu.outcome(Loaded.Loading(None), "done"), None)
    assertEquals(MapMenu.outcome(Loaded.Idle, "done"), None)
    assert(MapMenu.outcome(Loaded.Unreachable(None), "done").exists(_.contains("does not answer")))

  test("the markers draw the notes that have a place, with their text, and skip the rest"):
    val at = summon[DomValue[Note.At]].read("2026-12-24T12:00:00Z").toOption.get
    def note(target: Target): Note =
      Note(
        id = summon[DomValue[Note.Id]].read("00000000-0000-0000-0000-000000000001").toOption.get,
        target = target,
        text = Note.Text("gate"),
        title = Target.Title("Place on the map"),
        createdAt = at,
        updatedAt = at
      )
    val placed = note(MapMenu.point(pressed.at, Zoom.level(5), from = None, to = None))
    val unplaced =
      note(Target(Target.Kind.Source, Some(Target.Key("zz")), None, None, None, from = None, to = None, None))
    val features = MapMenu.markers(Vector(placed, unplaced)).field("features").elements
    assertEquals(features.size, 1)
    assertEquals(features.head.field("properties").field("text").asText, Some("gate"))
    assertEquals(
      features.head.field("geometry").field("coordinates").elements.flatMap(_.asNumber),
      Vector(23.5, 37.97)
    )
    assertEquals(MapMenu.markers(Vector.empty).field("features"), JsValue.Listed(Vector.empty))
