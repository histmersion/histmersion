package com.histmersion
package web.kernel.map

import munit.FunSuite

final class EasingSuite extends FunSuite:
  private val to = Camera(Position.degrees(latitude = 38, longitude = 35), Zoom.level(6))

  test("an animated move leaves the duration to the map, so no undefined duration reaches its easing"):
    val animated = MapSurface.easing(to, MapSurface.Motion.Animated)
    assertEquals(animated.entries.keySet, Set("center", "zoom", "essential"))
    assertEquals(animated.field("center").elements, Vector(JsValue.Number(35), JsValue.Number(38)))
    assertEquals(animated.field("zoom"), JsValue.Number(6))

  test("a still move is one of no duration"):
    assertEquals(MapSurface.easing(to, MapSurface.Motion.Still).field("duration"), JsValue.Number(0))
