package com.histmersion
package domain.catalogue.maptiles

import domain.kernel.problem.Problems

trait MapLayer:
  def generation: Option[MapTileService.Version] = None
  def cut(query: MapTileService.Query, coordinate: TileCoord, grid: TileGrid): Either[Problems, TileFeatures]
