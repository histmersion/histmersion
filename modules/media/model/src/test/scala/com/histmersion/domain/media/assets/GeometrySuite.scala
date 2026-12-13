package com.histmersion
package domain.media.assets

import domain.catalogue.places.Place

import munit.FunSuite

final class GeometrySuite extends FunSuite:
  private def point: Place.Point = Place.Point(lat = Place.Lat(40.0), lon = Place.Lon(34.5))

  test("point input and its stored projection have one immutable representation"):
    val supplied = Asset.Geometry.point(point)
    val decoded = Asset.Geometry.stored(
      Asset.Geometry.Wkb.lift.carried(Bytes.from(Vector(1.toByte))),
      Some(point),
      Asset.Geometry.Form.Point
    )
    assertEquals(decoded, supplied)
    assertEquals(decoded.position, Some(point))
    assertEquals(decoded.fold(point = _ => None, shape = Some(_)), None)

  test("non-point shapes retain their immutable encoding and the owner's point-on-surface projection"):
    val encoded = Asset.Geometry.Wkb.lift.carried(Bytes.from(Vector(1.toByte, 2.toByte)))
    val projected = Place.Point(lat = Place.Lat(2.0), lon = Place.Lon(2.0))
    val shape = Asset.Geometry.stored(encoded, Some(projected), Asset.Geometry.Form.Shape)
    assertEquals(shape.position, Some(projected))
    assertEquals(shape.fold(point = _ => None, shape = Some(_)), Some(encoded))
    assertEquals(Asset.Geometry.stored(encoded, None, Asset.Geometry.Form.Shape).position, None)

  test("a source's page metadata does not change its ownership"):
    val source = Asset.Source("zqfig2001_tell")
    val origin = Asset.Origin.Source(
      source,
      page = Some(Asset.Url("https://example.test/page")),
      original = Some(Asset.Url("https://example.test/original"))
    )
    assert(origin.belongsTo(source))
    assert(!origin.belongsTo(Asset.Source("zqfig2001_other")))
    assert(
      !Asset.Origin
        .Provider(Asset.Provider("zq-provider"), Asset.Key("zq-key"), page = None, original = None)
        .belongsTo(source)
    )
