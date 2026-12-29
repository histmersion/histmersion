package com.histmersion
package util.basemap

import munit.FunSuite

final class BaseMapSourceSuite extends FunSuite:
  private def status(available: Basemap.Status.Available, missing: Vector[Basemap.Text]): Basemap.Status =
    Basemap.Status(
      available = available,
      dir = Basemap.Status.Dir("/maps"),
      bbox = Basemap.Status.Bbox("world"),
      layers = Vector.empty,
      fetchCommand = Basemap.Status.FetchCommand("histmersion basemap fetch"),
      running = None,
      mapMaxZoom = Basemap.Status.MapMaxZoom(16),
      freeBytes = Basemap.Status.FreeBytes(0L),
      hints = Vector.empty,
      styles = Vector(
        Basemap.StyleState(
          id = Basemap.StyleState.Id("physical"),
          name = Basemap.StyleState.Name("Physical"),
          missing = missing
        )
      ),
      regions = Vector.empty
    )

  private def whole = status(Basemap.Status.Available.Available, Vector.empty)

  test("local and online are kept as set, whatever their case and spaces"):
    assertEquals(BaseMapSource.chosen(BaseMapSource.Word(" Online "), Some(whole)), BaseMapSource.Online)
    assertEquals(BaseMapSource.chosen(BaseMapSource.Word("local"), None), BaseMapSource.Local)

  test("auto is local once the stored extract draws a style whole, else online"):
    assertEquals(BaseMapSource.chosen(BaseMapSource.Word("auto"), Some(whole)), BaseMapSource.Local)
    assertEquals(
      BaseMapSource.chosen(
        BaseMapSource.Word("auto"),
        Some(status(Basemap.Status.Available.Available, Vector(Basemap.Text("terrain"))))
      ),
      BaseMapSource.Online
    )
    assertEquals(
      BaseMapSource
        .chosen(BaseMapSource.Word("auto"), Some(status(Basemap.Status.Available.Unavailable, Vector.empty))),
      BaseMapSource.Online
    )
    assertEquals(BaseMapSource.chosen(BaseMapSource.Word("auto"), None), BaseMapSource.Online)
