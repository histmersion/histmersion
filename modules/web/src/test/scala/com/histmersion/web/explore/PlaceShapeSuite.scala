package com.histmersion
package web.explore

import web.kernel.map.{Bounds, JsValue, Latitude, Longitude}

import munit.FunSuite

final class PlaceShapeSuite extends FunSuite:
  private def pair(longitude: Double, latitude: Double): JsValue =
    JsValue.listed(JsValue.Number(longitude), JsValue.Number(latitude))

  test("a shape's corners are every position of its geometry, however deeply nested"):
    val point =
      JsValue.record("type" -> JsValue.Text("Point"), "coordinates" -> pair(longitude = 25.0, latitude = 35.0))
    assertEquals(PlaceShape.corners(point), Vector((25.0, 35.0)))
    val polygon = JsValue.record(
      "type" -> JsValue.Text("MultiPolygon"),
      "coordinates" -> JsValue.listed(
        JsValue.listed(JsValue.listed(pair(longitude = 20.0, latitude = 36.0), pair(longitude = 28.0, latitude = 41.0)))
      )
    )
    assertEquals(PlaceShape.corners(polygon), Vector((20.0, 36.0), (28.0, 41.0)))
    val collection =
      JsValue.record("type" -> JsValue.Text("GeometryCollection"), "geometries" -> JsValue.listed(point, polygon))
    assertEquals(PlaceShape.corners(collection).size, 3)
    assertEquals(PlaceShape.corners(JsValue.Absent), Vector.empty)
    assertEquals(PlaceShape.around(Vector.empty), None)

  test("the map moves only when the view does not already show the chosen places"):
    val view = Bounds(
      west = Longitude.degrees(10.0),
      south = Latitude.degrees(30.0),
      east = Longitude.degrees(40.0),
      north = Latitude.degrees(45.0)
    )
    val inside = Bounds(
      west = Longitude.degrees(20.0),
      south = Latitude.degrees(36.0),
      east = Longitude.degrees(28.0),
      north = Latitude.degrees(41.0)
    )
    val beyond = Bounds(
      west = Longitude.degrees(20.0),
      south = Latitude.degrees(36.0),
      east = Longitude.degrees(50.0),
      north = Latitude.degrees(41.0)
    )
    assert(PlaceShape.shows(view = view, wanted = inside))
    assert(!PlaceShape.shows(view = view, wanted = beyond))
