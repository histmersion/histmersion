package com.histmersion
package web.explore

import web.kernel.map.JsValue

import munit.FunSuite

final class MapFootSuite extends FunSuite:
  test("the credits box stays open until the map moves, then folds, unless the reader chose"):
    assert(MapFoot.opened(picked = None, moved = false, warns = false))
    assert(!MapFoot.opened(picked = None, moved = true, warns = false))
    assert(MapFoot.opened(picked = Some(MapFoot.Fold.Open), moved = true, warns = false))
    assert(!MapFoot.opened(picked = Some(MapFoot.Fold.Folded), moved = false, warns = false))
    assertEquals(MapFoot.Fold.of(open = true), MapFoot.Fold.Open)

  test("a warning keeps the foot open after the map moves, until the reader folds it"):
    assert(MapFoot.opened(picked = None, moved = true, warns = true))
    assert(!MapFoot.opened(picked = Some(MapFoot.Fold.Folded), moved = true, warns = true))

  test("a vector map says it is today's terrain, a missing one how to download it, a trimmed one what it lacks"):
    val fetch = "histmersion basemap fetch"
    val present = BaseMap.Offline.of(BaseMap.Downloaded.Present)
    val past = ExplorePage.footNotice(Some(BaseMap.Physical), present, fetch)
    assertEquals(past.map(_.kind), Some(MapFoot.Notice.Kind.Past))
    assert(past.exists(notice => notice.text.startsWith("Today's terrain") && !notice.warns))
    assertEquals(ExplorePage.footNotice(Some(BaseMap.Standard), present, fetch), None)
    val missing = ExplorePage.footNotice(Some(BaseMap.Readable), BaseMap.Offline.of(BaseMap.Downloaded.Absent), fetch)
    assertEquals(missing.map(_.kind), Some(MapFoot.Notice.Kind.Missing))
    assert(missing.exists(_.text.contains(s"`$fetch`")))
    val trimmed = BaseMap.Offline(
      downloaded = BaseMap.Downloaded.Present,
      source = BaseMap.Source.Online,
      lacking = Map(BaseMap.Readable -> Vector("buildings"))
    )
    val lacking = ExplorePage.footNotice(Some(BaseMap.Readable), trimmed, fetch)
    assertEquals(lacking.map(_.kind), Some(MapFoot.Notice.Kind.Lacking))
    assert(lacking.exists(_.text.contains("buildings")))

  test("a notice's link joins the documentation's address and the page"):
    val page = "how-to/offline.md"
    assertEquals(MapFoot.page(base = "https://d.org/guide/", path = page), "https://d.org/guide/how-to/offline.md")
    assertEquals(MapFoot.page(base = "https://d.org/guide", path = page), "https://d.org/guide/how-to/offline.md")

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
