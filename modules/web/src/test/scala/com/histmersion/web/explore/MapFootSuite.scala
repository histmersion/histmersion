package com.histmersion
package web.explore

import web.kernel.map.JsValue

import munit.FunSuite

final class MapFootSuite extends FunSuite:
  test("the credits box stays open until the map moves, then folds, unless the reader chose"):
    assert(MapFoot.opened(picked = None, moved = false))
    assert(!MapFoot.opened(picked = None, moved = true))
    assert(MapFoot.opened(picked = Some(MapFoot.Fold.Open), moved = true))
    assert(!MapFoot.opened(picked = Some(MapFoot.Fold.Folded), moved = false))
    assertEquals(MapFoot.Fold.of(open = true), MapFoot.Fold.Open)

  test("the credits are every source's attribution, each once, split at the style's separators"):
    val style = JsValue.record(
      "sources" -> JsValue.record(
        "land" -> JsValue.record("attribution" -> JsValue.Text("© ESA WorldCover · terrain © Mapterhorn")),
        "names" -> JsValue.record("attribution" -> JsValue.Text("© ESA WorldCover")),
        "points" -> JsValue.record("type" -> JsValue.Text("geojson"))
      )
    )
    assertEquals(MapFoot.credits(style), Vector("terrain © Mapterhorn", "© ESA WorldCover"))
    assertEquals(MapFoot.credits(JsValue.record()), Vector.empty)
    assertEquals(
      MapFoot.kept(Vector("© ESA", "© OpenStreetMap contributors", "OpenStreetMap France")),
      Vector("© OpenStreetMap contributors")
    )
    assertEquals(
      MapFoot.markup(Vector("<a href=\"https://x.org\">X</a>", "<script>y</script>")).markup.contains("<script>"),
      false
    )
