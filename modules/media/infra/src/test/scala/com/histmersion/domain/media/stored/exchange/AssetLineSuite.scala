package com.histmersion
package domain.media.stored.exchange

import domain.catalogue.places.Place
import domain.media.assets.Asset
import kernel.boundary.geometry.Ewkb
import util.data.exchange.{Bundle, Kind}

import munit.FunSuite

final class AssetLineSuite extends FunSuite:
  test("an in-memory point writes the original archive's EWKB with its SRID"):
    val point = Asset.Geometry.point(Place.Point(lat = Place.Lat(40.0), lon = Place.Lon(34.6)))
    val hex = Ewkb.Hex("0101000020e6100000cdcccccccc4c41400000000000004440")
    assertEquals(AssetLine.Geometry.of(point), Right(hex))
    assertEquals(AssetLine.Geometry.geometry(hex).flatMap(AssetLine.Geometry.of), Right(hex))

  test("a non-point EWKB geometry round-trips through the shared codec"):
    val hex = Ewkb.Hex("0102000020e61000000200000000000000000000000000000000000000000000000000f03f000000000000f03f")
    assertEquals(AssetLine.Geometry.geometry(hex).flatMap(AssetLine.Geometry.of), Right(hex))

  test("malformed or unsupported geometry refuses the carried asset"):
    Vector(Ewkb.Hex("xyz"), Ewkb.Hex(""), Ewkb.Hex("0101000020110f0000")).foreach { hex =>
      assertEquals(
        AssetLine.Geometry.geometry(hex).left.map(_.head),
        Left(Bundle.Refused.InvalidRecord(Kind.Asset.entry, Bundle.File.Lines(1)))
      )
    }
