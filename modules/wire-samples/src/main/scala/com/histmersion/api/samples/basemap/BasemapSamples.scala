package com.histmersion
package api.samples.basemap

import api.basemap.Basemap
import api.samples.WireSample

object BasemapSamples:
  def status: Basemap.Status =
    Basemap.Status(
      available = Basemap.Status.Available(literal = true),
      dir = Basemap.Status.Dir("fixture"),
      bbox = Basemap.Status.Bbox("-180,-85,180,85"),
      layers = Vector.empty,
      fetchCommand = Basemap.Status.FetchCommand("basemap fetch"),
      running = None,
      mapMaxZoom = Basemap.Status.MapMaxZoom(14),
      freeBytes = Basemap.Status.FreeBytes(1000L),
      hints = Vector.empty,
      styles = Vector.empty,
      regions = Vector.empty
    )

  def exported: Vector[WireSample] = Vector(WireSample.of(WireSample.File("basemap/status"), status))
