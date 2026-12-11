package com.histmersion
package util.basemap

import munit.FunSuite

final class RegionBoundsSuite extends FunSuite:
  private def bbox(input: Basemap.Status.Bbox): Basemap.Status.Bbox =
    PmTilesExtract.bounds(input).getOrElse(fail("valid region")).bbox

  test("world retains the original application's latitude limits"):
    assertEquals(bbox(Basemap.Status.Bbox("world")), Basemap.Status.Bbox("-180.0,-85.05,180.0,85.05"))
    assertEquals(bbox(Basemap.Status.Bbox(" WORLD ")), Basemap.Status.Bbox("-180.0,-85.05,180.0,85.05"))

  test("explicit numeric polar bounds remain available and are rendered canonically"):
    assertEquals(bbox(Basemap.Status.Bbox("-180,-90,180,90")), Basemap.Status.Bbox("-180.0,-90.0,180.0,90.0"))
    assertEquals(bbox(Basemap.Status.Bbox("20,34,30,42")), Basemap.Status.Bbox("20.0,34.0,30.0,42.0"))

  test("configured focus regions keep the canonical original status coordinates"):
    assertEquals(
      Basemap.Focus.region(Basemap.Text("aegean 20,34,30,42")),
      Right(
        Basemap.Focus.Name("aegean") -> Basemap.Status.Bbox("20.0,34.0,30.0,42.0")
      )
    )
    assertEquals(
      Basemap.Focus.region(Basemap.Text("global world")),
      Right(
        Basemap.Focus.Name("global") -> Basemap.Status.Bbox("-180.0,-85.05,180.0,85.05")
      )
    )

  test("invalid coordinates are refused before a configured region is constructed"):
    Vector("aegean 30,34,20,42", "aegean 20,42,30,34", "aegean 20,NaN,30,42", "aegean 20,34,30,91")
      .foreach(input => assert(Basemap.Focus.region(Basemap.Text.lifted(input)).isLeft))
