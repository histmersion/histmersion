package com.histmersion
package domain.catalogue.events

import domain.catalogue.places.Place

import munit.FunSuite

final class GeometryCodecSuite extends FunSuite:
  test("WKT storage projections retain every geometry dimension and collection"):
    val fixtures = Vector(
      ("POINT (25.4 36.4)", """{"type":"Point","coordinates":[25.4,36.4]}"""),
      ("POINT Z (25.4 36.4 100)", """{"type":"Point","coordinates":[25.4,36.4,100]}"""),
      ("POINT EMPTY", """{"type":"Point","coordinates":[]}"""),
      ("MULTIPOINT ((1 2),(3 4))", """{"type":"MultiPoint","coordinates":[[1,2],[3,4]]}"""),
      ("LINESTRING (0 0,1 1)", """{"type":"LineString","coordinates":[[0,0],[1,1]]}"""),
      (
        "MULTILINESTRING ((0 0,1 1),(2 2,3 3))",
        """{"type":"MultiLineString","coordinates":[[[0,0],[1,1]],[[2,2],[3,3]]]}"""
      ),
      ("POLYGON ((0 0,1 0,1 1,0 0))", """{"type":"Polygon","coordinates":[[[0,0],[1,0],[1,1],[0,0]]]}"""),
      ("MULTIPOLYGON (((0 0,1 0,1 1,0 0)))", """{"type":"MultiPolygon","coordinates":[[[[0,0],[1,0],[1,1],[0,0]]]]}"""),
      (
        "GEOMETRYCOLLECTION (POINT (1 2),LINESTRING (0 0,1 1))",
        """{"type":"GeometryCollection","geometries":[{"type":"Point","coordinates":[1,2]},{"type":"LineString","coordinates":[[0,0],[1,1]]}]}"""
      )
    )
    fixtures.foreach { (wkt, expected) =>
      val parsed = GeometryCodec().fromWkt(GeometryCodec.Wkt.lift.carried(Event.Geometry.lifted(wkt)))
      assertEquals(parsed.map(Event.Geometry.rawOf), Right(expected), wkt)
    }
    Vector("NOT_GEOMETRY (1 2)", "POINT (bad 2)", "POINT (1 2", "POINT (1 2) extra").foreach { wkt =>
      assert(GeometryCodec().fromWkt(GeometryCodec.Wkt.lift.carried(Event.Geometry.lifted(wkt))).isLeft, wkt)
    }

  private def read(document: String): Event.Geometry.Shape =
    GeometryCodec().parse(Event.Geometry.lifted(document)).getOrElse(fail("geometry"))

  private def anchor(shape: Event.Geometry.Shape): Option[(Double, Double)] =
    shape.anchor.map(point => (Place.Lon.rawOf(point.lon), Place.Lat.rawOf(point.lat)))

  test("point projections retain their coordinates and ignore a finite height"):
    assertEquals(anchor(read("""{"type":"Point","coordinates":[25.4,36.4,100]}""")), Some((25.4, 36.4)))

  test("line projections choose the interior vertex closest to the length-weighted centre"):
    assertEquals(anchor(read("""{"type":"LineString","coordinates":[[0,5],[0,0],[0,10]]}""")), Some((0.0, 0.0)))
    assertEquals(anchor(read("""{"type":"LineString","coordinates":[[0,5],[0,10]]}""")), Some((0.0, 5.0)))

  test("polygon scanlines select an interior interval and avoid a hole"):
    val shape =
      read("""{"type":"Polygon","coordinates":[[[0,0],[10,0],[10,10],[0,10],[0,0]],[[2,3],[8,3],[8,7],[2,7],[2,3]]]}""")
    assertEquals(anchor(shape), Some((1.0, 5.0)))
    assert(shape.hasOutline)

  test("multiple polygons choose the widest interior interval"):
    val shape = read(
      """{"type":"MultiPolygon","coordinates":[[[[0,0],[10,0],[10,1],[0,1],[0,0]]],[[[20,20],[22,20],[22,24],[20,24],[20,20]]]]}"""
    )
    assertEquals(anchor(shape), Some((5.0, 0.5)))

  test("mixed collections use the highest dimension for anchors and every dimension for bounds"):
    val shape = read(
      """{"type":"GeometryCollection","geometries":[{"type":"Point","coordinates":[100,80]},{"type":"Polygon","coordinates":[[[0,0],[10,0],[10,10],[0,10],[0,0]]]}]}"""
    )
    assertEquals(anchor(shape), Some((5.0, 5.0)))
    assert(!shape.hasOutline)
    assert(
      shape.overlaps(
        Event.Query
          .Area(minLon = Place.Lon(99.0), minLat = Place.Lat(79.0), maxLon = Place.Lon(101.0), maxLat = Place.Lat(81.0))
      )
    )

  test("an empty collection has neither an anchor nor an envelope intersection"):
    val shape = read("""{"type":"GeometryCollection","geometries":[]}""")
    assertEquals(anchor(shape), None)
    assert(
      !shape.overlaps(
        Event.Query
          .Area(minLon = Place.Lon(0.0), minLat = Place.Lat(0.0), maxLon = Place.Lon(1.0), maxLat = Place.Lat(1.0))
      )
    )

  test("invalid JSON, coordinates, lines and rings are refused"):
    Vector(
      "not JSON",
      """{"type":"Point","coordinates":[1,"bad"]}""",
      """{"type":"Point","coordinates":[1,2,"bad"]}""",
      """{"type":"Point","coordinates":[1e999,2]}""",
      """{"type":"LineString","coordinates":[[1,2]]}""",
      """{"type":"Polygon","coordinates":[[[0,0],[1,0],[1,1],[0,1]]]}""",
      """{"type":"Circle","coordinates":[1,2]}"""
    ).foreach(document => assert(GeometryCodec().parse(Event.Geometry.lifted(document)).isLeft))
