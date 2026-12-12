package com.histmersion
package domain.catalogue.maptiles

import api.kernel.problem.Problem as WireProblem
import kernel.boundary.text.Show.shown

object MapTilesAnswers:
  def wire(problem: MapTileService.Problem): WireProblem = problem match
    case MapTileService.Problem.UnknownLayer(raw) =>
      entry(
        WireProblem.Case("UnknownLayer"),
        TileFeatures.Text.lifted(s"unknown tile layer ${raw.shown} (available: sites, events, media)")
      )
    case MapTileService.Problem.ZoomWithin(zoom, maximum) =>
      entry(
        WireProblem.Case("ZoomWithin"),
        TileFeatures.Text.lifted(s"tile zoom ${zoom.shown} must be between 0 and ${maximum.shown}")
      )
    case MapTileService.Problem.TileWithin(column, row, zoom) =>
      entry(
        WireProblem.Case("TileWithin"),
        TileFeatures.Text.lifted(s"tile ${zoom.shown}/${column.shown}/${row.shown} is outside the tile grid")
      )
    case MapTileService.Problem.LayerUnavailable(layer) =>
      entry(
        WireProblem.Case("LayerUnavailable"),
        TileFeatures.Text.lifted(s"the ${layer.wire} tile layer is not registered")
      )
    case MapTileService.Problem.InvalidCoordinate =>
      entry(
        WireProblem.Case("InvalidCoordinate"),
        TileFeatures.Text("a tile feature is outside the vector format's coordinate range")
      )
    case MapTileService.Problem.UnknownGroup(_) =>
      entry(WireProblem.Case("UnknownGroup"), TileFeatures.Text("a stored map-change group is unknown"))

  private def entry(kind: WireProblem.Case, text: TileFeatures.Text): WireProblem =
    WireProblem(WireProblem.Group("maptiles"), kind, WireProblem.Text.lift.carried(text))
