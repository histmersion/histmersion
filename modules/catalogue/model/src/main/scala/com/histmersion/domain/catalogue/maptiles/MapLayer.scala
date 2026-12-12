package com.histmersion
package domain.catalogue.maptiles

import domain.kernel.database.ReadTx
import domain.kernel.problem.Problems

trait MapLayer:
  def cut(query: MapTileService.Query, coordinate: TileCoord, grid: TileGrid)(using
      ReadTx
  ): Either[Problems, TileFeatures]
