package com.histmersion
package domain.catalogue.maptiles

import domain.catalogue.maptiles.stored.SiteTileRow
import domain.catalogue.places.Place
import domain.kernel.time.Year

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

final class SiteTileRowSuite extends FunSuite:
  test("selection cache keys share coordinates and types but retain evidence and modern-window generations"):
    val settings = MapTileServiceContract.settings.get()
    val query =
      MapTileService.Query(MapTileService.Layer.Sites, TileCoord.Zoom(1), TileCoord.Column(0L), TileCoord.Row(0L))
    val versions = Map(
      MapTileService.Group.Places -> MapTileService.Version(1L),
      MapTileService.Group.Events -> MapTileService.Version(1L)
    )
    val key = SiteTileRepo.key(query, settings, versions)
    val elsewhere = query
      .modify(_.column)
      .setTo(TileCoord.Column(1L))
      .modify(_.siteType)
      .setTo(Some(TileFeatures.Text("settlement")))
      .modify(_.undated)
      .setTo(MapTileService.Undated.Include)
    assertEquals(SiteTileRepo.key(elsewhere, settings, versions), key)
    assertNotEquals(
      SiteTileRepo.key(query.modify(_.events.filter.from).setTo(Some(Year(-100L))), settings, versions),
      key
    )
    assertNotEquals(SiteTileRepo.key(query, settings.modify(_.modernFrom).setTo(Year(1900L)), versions), key)
    assertNotEquals(
      SiteTileRepo.key(query, settings, versions.updated(MapTileService.Group.Events, MapTileService.Version(2L))),
      key
    )

  private def point(lon: Double, lat: Double): SiteTileRow =
    val longitude = Place.Lon.lifted(lon)
    val latitude = Place.Lat.lifted(lat)
    val (mx, my) = TileCoord.mercator(latitude, longitude)
    SiteTileRow(
      id = TileCell.Key("projection"),
      lon = longitude,
      lat = latitude,
      span = SiteWindow.Span(start = Some(SiteWindow.Edge(0L)), end = Some(SiteWindow.Edge(300L))),
      modern = Place.Properties.Modern.Absent,
      siteType = Some(TileFeatures.Text("settlement")),
      middle = Some(TileFeatures.Real(150.0)),
      undated = false,
      unitX = TileFeatures.Real.lifted(mx),
      unitY = TileFeatures.Real.lifted(my)
    )

  test("cached SQL coordinates retain polar and antimeridian points in the outer tiles"):
    val east = TileCoord
      .of(z = TileCoord.Zoom(1), x = TileCoord.Column(1L), y = TileCoord.Row(0L), maximum = TileCoord.Zoom(6))
      .toOption
      .get
    val west = TileCoord
      .of(z = TileCoord.Zoom(1), x = TileCoord.Column(0L), y = TileCoord.Row(0L), maximum = TileCoord.Zoom(6))
      .toOption
      .get
    assert(point(lon = 180.0, lat = 90.0).within(east))
    assert(!point(lon = 180.0, lat = 90.0).within(west))
    assert(point(lon = -180.0, lat = 90.0).within(west))

  test("cached numeric projections retain geometry and the opaque range without constructing calendar years"):
    val row = point(lon = 34.123456789012345, lat = -85.0511287798)
    assertEquals(row.candidate.lon, row.lon)
    assertEquals(row.candidate.lat, row.lat)
    assertEquals(row.candidate.projection, Some(row.projection))
    assertEquals(row.span, SiteWindow.Span(start = Some(SiteWindow.Edge(0L)), end = Some(SiteWindow.Edge(300L))))
    assert(Year.fromLong(0L).isLeft)

  private def site(span: SiteWindow.Span, modern: Place.Properties.Modern, id: String): SiteTileRow =
    val row = point(lon = 10.0, lat = 10.0)
    row
      .modify(_.id)
      .setTo(TileCell.Key.lift.carried(TileFeatures.Text.lifted(id)))
      .modify(_.span)
      .setTo(span)
      .modify(_.modern)
      .setTo(modern)
      .modify(_.undated)
      .setTo(span.undated)

  test("a snapshot selects in memory what the window's SQL selected, evidence deciding the undated sites"):
    val undated = SiteWindow.Span(start = None, end = None)
    val bronze = SiteWindow.Span(start = Some(SiteWindow.Edge(-1600L)), end = Some(SiteWindow.Edge(-1200L)))
    val rows = Vector(
      site(bronze, Place.Properties.Modern.Absent, "dated"),
      site(undated, Place.Properties.Modern.Absent, "attested"),
      site(undated, Place.Properties.Modern.Absent, "silent"),
      site(undated, Place.Properties.Modern.Present, "modern")
    ).map(row => row -> row.candidate)
    val snapshot = SiteTileRepo.Snapshot(
      Map.empty,
      rows,
      Map(
        TileCell.Key("attested") -> Vector(
          SiteWindow.Span(start = Some(SiteWindow.Edge(-1300L)), end = Some(SiteWindow.Edge(-1290L)))
        )
      )
    )
    def window(from: Option[SiteWindow.Edge], to: Option[SiteWindow.Edge]): SiteWindow =
      SiteWindow(from = from, to = to, modernFrom = SiteWindow.Edge(1500L))
    assertEquals(snapshot.selected(window(from = None, to = None)), Vector[Byte](1, 1, 0, 1))
    assertEquals(
      snapshot.selected(window(from = Some(SiteWindow.Edge(-1300L)), to = Some(SiteWindow.Edge(-1300L)))),
      Vector[Byte](1, 1, 0, 0)
    )
    assertEquals(
      snapshot.selected(window(from = Some(SiteWindow.Edge(1L)), to = Some(SiteWindow.Edge(2000L)))),
      Vector[Byte](0, 0, 0, 1)
    )
    assertEquals(
      snapshot.selected(window(from = Some(SiteWindow.Edge(-1250L)), to = Some(SiteWindow.Edge(-1100L)))),
      Vector[Byte](1, 0, 0, 0)
    )
