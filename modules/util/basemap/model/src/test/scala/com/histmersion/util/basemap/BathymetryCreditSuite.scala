package com.histmersion
package util.basemap

import munit.FunSuite

final class BathymetryCreditSuite extends FunSuite:
  private val etopo1 = Basemap.Text("ETOPO1 (NOAA)")
  private val gebco = Basemap.Text("GEBCO 2026")

  test("a different extract credits ETOPO1 outside it when on-demand fetching is enabled"):
    assertEquals(
      BathymetryCredit.attribution(Some(gebco), etopo1, BasemapService.Demand.Enabled.Enabled),
      Basemap.Text("GEBCO 2026; outside it, ETOPO1 (NOAA)")
    )

  test("disabled on-demand fetching preserves only the extract credit"):
    assertEquals(
      BathymetryCredit.attribution(Some(gebco), etopo1, BasemapService.Demand.Enabled.Disabled),
      gebco
    )

  test("the same extract and outside source are credited once"):
    assertEquals(
      BathymetryCredit.attribution(Some(etopo1), etopo1, BasemapService.Demand.Enabled.Enabled),
      etopo1
    )

  test("a missing or blank extract attribution falls back to ETOPO1"):
    Vector(None, Some(Basemap.Text("")), Some(Basemap.Text(" \t\n"))).foreach { extract =>
      BasemapService.Demand.Enabled.values.foreach { enabled =>
        assertEquals(BathymetryCredit.attribution(extract, etopo1, enabled), etopo1)
      }
    }

  test("nonblank recorded attribution keeps its original whitespace"):
    assertEquals(
      BathymetryCredit.attribution(Some(Basemap.Text(" GEBCO 2026 ")), etopo1, BasemapService.Demand.Enabled.Enabled),
      Basemap.Text(" GEBCO 2026 ; outside it, ETOPO1 (NOAA)")
    )
