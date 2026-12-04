package com.histmersion.domain.kernel.geo

import munit.FunSuite

final class GeoLawSuite extends FunSuite:
  test("a latitude is within the poles, a longitude within the antimeridian, both bounds included"):
    assertEquals(LatLon(Latitude(-90.0), Longitude(180.0)), LatLon(Latitude(-90.0), Longitude(180.0)))
    assertNotEquals(LatLon(Latitude(41.0), Longitude(29.0)), LatLon(Latitude(29.0), Longitude(41.0)))
    assert(compileErrors("Latitude(90.5)").nonEmpty)
    assert(compileErrors("Latitude(-90.5)").nonEmpty)
    assert(compileErrors("Longitude(180.5)").nonEmpty)
    assert(compileErrors("Longitude(-180.5)").nonEmpty)

  test("a latitude is no longitude"):
    assert(compileErrors("val longitude: Longitude = Latitude(10.0)").nonEmpty)
