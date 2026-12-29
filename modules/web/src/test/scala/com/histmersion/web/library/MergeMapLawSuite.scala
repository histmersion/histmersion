package com.histmersion
package web.library

import web.kernel.map.{JsValue, Position}

import munit.FunSuite

final class MergeMapLawSuite extends FunSuite:
  test("a point gives its one position"):
    assertEquals(
      MergeMap.positions(JsValue.parsed("""{"type":"Point","coordinates":[22.75,37.73]}""")),
      Vector(Position.degrees(latitude = 37.73, longitude = 22.75))
    )

  test("a polygon gives every corner, a collection every member's"):
    val polygon = """{"type":"Polygon","coordinates":[[[22,37],[23,37],[23,38],[22,37]]]}"""
    assertEquals(MergeMap.positions(JsValue.parsed(polygon)).size, 4)
    val mixed =
      s"""{"type":"GeometryCollection","geometries":[$polygon,{"type":"Point","coordinates":[10,20]}]}"""
    assertEquals(MergeMap.positions(JsValue.parsed(mixed)).size, 5)

  test("a bare geometry is wrapped as a one-feature collection"):
    val wrapped = MergeMap.collection(JsValue.parsed("""{"type":"Point","coordinates":[1,2]}"""))
    assertEquals(wrapped.field("type").asText, Some("FeatureCollection"))
    assertEquals(wrapped.field("features").elements.size, 1)
    val feature = wrapped.field("features").elements.head
    assertEquals(feature.field("geometry").field("type").asText, Some("Point"))

  test("each side draws on its own source"):
    assertNotEquals(MergeMap.Side.Here.source, MergeMap.Side.Bundle.source)
