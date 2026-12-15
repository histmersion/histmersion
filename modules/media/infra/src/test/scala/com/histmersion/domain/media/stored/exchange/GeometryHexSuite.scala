package com.histmersion
package domain.media.stored.exchange

import domain.catalogue.places.Place
import domain.media.assets.Asset
import util.data.exchange.{Bundle, Kind}

import munit.FunSuite

final class GeometryHexSuite extends FunSuite:
  test("an in-memory point writes the original archive's EWKB with its SRID"):
    val point = Asset.Geometry.point(Place.Point(lat = Place.Lat(40.0), lon = Place.Lon(34.6)))
    val hex = GeometryHex("0101000020e6100000cdcccccccc4c41400000000000004440")
    assertEquals(GeometryHex.of(point), Right(hex))
    assertEquals(GeometryHex.geometry(hex).flatMap(GeometryHex.of), Right(hex))

  test("a non-point EWKB geometry round-trips through the shared codec"):
    val hex = GeometryHex("0102000020e61000000200000000000000000000000000000000000000000000000000f03f000000000000f03f")
    assertEquals(GeometryHex.geometry(hex).flatMap(GeometryHex.of), Right(hex))

  test("malformed or unsupported geometry refuses the carried asset"):
    Vector(GeometryHex("xyz"), GeometryHex(""), GeometryHex("0101000020110f0000")).foreach { hex =>
      assertEquals(
        GeometryHex.geometry(hex).left.map(_.head),
        Left(Bundle.Refused.InvalidRecord(Kind.Asset.entry, Bundle.File.Lines(1)))
      )
    }
