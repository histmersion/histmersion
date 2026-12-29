package com.histmersion
package web.explore

import api.kernel.time.Year
import api.library.findings.Finding
import api.library.search.Search
import api.settings.instance.UiConfig
import web.kernel.map.{Bounds, Latitude, Longitude, Viewport}
import web.kernel.route.Hashed
import web.windows.{UiState, WindowKey}

import munit.FunSuite

final class ExploreJoinSuite extends FunSuite:
  private val time =
    UiConfig.Time(min = Year(-12000L), max = Year(2026L), defaultFrom = Year(-3500L), defaultTo = Year(-500L))

  test("the map uses the timeline's configured span, ordering and limits"):
    assertEquals(Filter.none.span(time), Regions(Year(-3500L), Year(-500L)))
    assertEquals(
      Filter.none.during(start = Some(Year(-1100L)), end = Some(Year(-1300L))).span(time),
      Regions(Year(-1300L), Year(-1100L))
    )
    assertEquals(
      Filter.none.during(start = Some(Year(-20000L)), end = Some(Year(3000L))).span(time),
      Regions(Year(-12000L), Year(2026L))
    )
    assertEquals(
      Filter.none.during(start = Some(Year(-1L)), end = Some(Year(1L))).span(time),
      Regions(Year(-1L), Year(1L))
    )

  test("everywhere, the map asks for the server's page of findings; on the map, a bounded request for the view"):
    val view = Filter.Box(Finding.Degrees(20.0), Finding.Degrees(30.0), Finding.Degrees(40.0), Finding.Degrees(45.0))
    val elsewhere =
      Filter.Box(Finding.Degrees(-80.0), Finding.Degrees(-10.0), Finding.Degrees(-60.0), Finding.Degrees(5.0))
    val most = Search.Count(2000)
    val anywhere = Filter.none.searching(Filter.words("bronze")).framed(Some(elsewhere))
    val everywhere = PointPanel.spotsAsked(anywhere, view, time, most).filter
    assertEquals((everywhere.minLon, everywhere.maxLat, everywhere.limit), (None, None, None))
    assertEquals((everywhere.from, everywhere.to, everywhere.q), (None, None, Filter.words("bronze")))
    val inView = PointPanel.spotsAsked(anywhere.scoped(Filter.Scope.InView), view, time, most).filter
    assertEquals(
      (inView.minLon, inView.minLat, inView.maxLon, inView.maxLat),
      (Some(view.west), Some(view.south), Some(view.east), Some(view.north))
    )
    assertEquals((inView.limit, inView.offset), (Some(most), None))

  test("the map's findings follow the period only once one is chosen, as master's map does"):
    val view = Filter.Box(Finding.Degrees(20.0), Finding.Degrees(30.0), Finding.Degrees(40.0), Finding.Degrees(45.0))
    val chosen = Filter.none.during(start = Some(Year(-2000L)), end = None)
    val asked = PointPanel.spotsAsked(chosen, view, time, Search.Count(2000)).filter
    assertEquals((asked.from, asked.to), (Some(Year(-2000L)), Some(Year(-500L))))

  test("a hovered point's card wins over the region under it"):
    val at = Viewport.Pixels.of(1)
    val point = HoverCard(title = "Ugarit", note = "finding", x = at, y = at)
    val region = HoverCard(title = "Levant", note = "region", x = at, y = at)
    assertEquals(HoverCard.uppermost(point = Some(point), region = Some(region)), Some(point))
    assertEquals(HoverCard.uppermost(point = None, region = Some(region)), Some(region))
    assertEquals(HoverCard.uppermost(point = None, region = None), None)

  test("a viewport crossing the antimeridian reaches the shared query without reversing its bounds"):
    val bounds = Bounds(
      west = Longitude.degrees(170.0),
      south = Latitude.degrees(-10.0),
      east = Longitude.degrees(-170.0),
      north = Latitude.degrees(10.0)
    )
    val filter = Filter.none.searching(Filter.words("bronze")).framed(Some(Filter.Box.of(bounds)))
    val query = filter.scoped(Filter.Scope.InView).asked(limit = None, offset = None)
    assertEquals(query.q, Filter.words("bronze"))
    assertEquals(query.minLon, Some(Finding.Degrees(170.0)))
    assertEquals(query.maxLon, Some(Finding.Degrees(-170.0)))
    assertEquals(query.minLat, Some(Finding.Degrees(-10.0)))
    assertEquals(query.maxLat, Some(Finding.Degrees(10.0)))

  test("filter, window, map and layer edits preserve each other's hash state"):
    val hashed = summon[Hashed[UiState]]
    val original = hashed.state(Hashed.entries("#open=about&base=muted&layer.events=shown&q=bronze&tab=articles"))
    assert(original.layers.visible(PointLayers.Kind.Events))
    val filtered = original.filtered(_.during(start = Some(Year(-1300L)), end = Some(Year(-1100L))))
    assertEquals((filtered.open, filtered.map, filtered.layers), (original.open, original.map, original.layers))
    val moved = filtered.mapped(_.moving(MapMotion.Never)).showing(Vector(WindowKey.Jobs))
    assertEquals((moved.filter, moved.tab, moved.layers), (filtered.filter, filtered.tab, filtered.layers))
    val toggled = moved.layered(_.toggle(PointLayers.Kind.Sites))
    assertEquals(
      (toggled.open, toggled.map, toggled.filter, toggled.tab),
      (moved.open, moved.map, moved.filter, moved.tab)
    )
    assertEquals(hashed.state(Hashed.entries(Hashed.fragment(hashed.entries(toggled)))), toggled)
