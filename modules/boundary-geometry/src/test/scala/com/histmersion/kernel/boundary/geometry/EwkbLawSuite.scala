package com.histmersion
package kernel.boundary.geometry

import munit.FunSuite

final class EwkbLawSuite extends FunSuite:
  private def point(x: Double, y: Double): Ewkb.Position =
    Ewkb.Position(x = Ewkb.Coordinate.of(x), y = Ewkb.Coordinate.of(y))

  private val zero = point(x = 0, y = 0)
  private val one = point(x = 1, y = 1)
  private val line: Vector[Ewkb.Position] = Vector(zero, one)
  private val ring: Vector[Ewkb.Position] = Vector(zero, point(x = 1, y = 0), one, zero)

  private val postgis: Vector[(Ewkb.Geometry, String)] = Vector(
    Ewkb.Geometry.Point(point(x = 34.6, y = 40)) -> "0101000020e6100000cdcccccccc4c41400000000000004440",
    Ewkb.Geometry.LineString(
      line
    ) -> "0102000020e61000000200000000000000000000000000000000000000000000000000f03f000000000000f03f",
    Ewkb.Geometry.Polygon(
      Vector(ring)
    ) -> "0103000020e6100000010000000400000000000000000000000000000000000000000000000000f03f0000000000000000000000000000f03f000000000000f03f00000000000000000000000000000000",
    Ewkb.Geometry.MultiPoint(
      line
    ) -> "0104000020e6100000020000000101000000000000000000000000000000000000000101000000000000000000f03f000000000000f03f",
    Ewkb.Geometry.MultiLineString(
      Vector(line)
    ) -> "0105000020e61000000100000001020000000200000000000000000000000000000000000000000000000000f03f000000000000f03f",
    Ewkb.Geometry.MultiPolygon(
      Vector(Vector(ring))
    ) -> "0106000020e6100000010000000103000000010000000400000000000000000000000000000000000000000000000000f03f0000000000000000000000000000f03f000000000000f03f00000000000000000000000000000000",
    Ewkb.Geometry.Collection(
      Vector(Ewkb.Geometry.Point(zero), Ewkb.Geometry.LineString(line))
    ) -> "0107000020e61000000200000001010000000000000000000000000000000000000001020000000200000000000000000000000000000000000000000000000000f03f000000000000f03f"
  )

  test("read and write equal PostGIS ST_AsEWKB for every archive geometry family"):
    postgis.foreach { (geometry, hex) =>
      assertEquals(Ewkb.write(geometry).map(Ewkb.Hex.text), Some(hex))
      assertEquals(Ewkb.read(Ewkb.Hex.of(hex)), Some(geometry))
      assertEquals(Ewkb.write(geometry).flatMap(Ewkb.read), Some(geometry))
    }

  test("read big endian WKB without an SRID and canonicalize to EWKB"):
    val value = Ewkb.Hex.of("000000000100000000000000000000000000000000")
    assertEquals(Ewkb.read(value), Some(Ewkb.Geometry.Point(zero)))
    assertEquals(Ewkb.read(value).flatMap(Ewkb.write), Ewkb.write(Ewkb.Geometry.Point(zero)))

  test("reject truncation, trailing bytes, unknown dimensions, SRIDs and invalid children"):
    val valid = postgis.head._2
    Vector(
      "",
      "zz",
      "0101",
      valid + "00",
      "02" + valid.drop(2),
      valid.replace("0101000020", "01010000a0"),
      valid.replace("e6100000", "110f0000"),
      "0104000020e610000001000000010200000000000000"
    ).foreach { value =>
      assertEquals(Ewkb.read(Ewkb.Hex.of(value)), None)
    }
    valid.indices.filter(_ % 2 == 0).foreach { length =>
      assertEquals(Ewkb.read(Ewkb.Hex.of(valid.take(length))), None)
    }
    assertEquals(Ewkb.write(Ewkb.Geometry.Point(point(x = Double.NaN, y = 0))), None)

  test("empty collections and nested collections round trip"):
    val values = Vector(
      Ewkb.Geometry.Collection(Vector.empty),
      Ewkb.Geometry.Collection(Vector(Ewkb.Geometry.Collection(Vector(Ewkb.Geometry.LineString(line)))))
    )
    values.foreach(value => assertEquals(Ewkb.write(value).flatMap(Ewkb.read), Some(value)))
