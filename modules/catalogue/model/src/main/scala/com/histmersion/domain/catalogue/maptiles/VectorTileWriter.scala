package com.histmersion
package domain.catalogue.maptiles

import domain.kernel.problem.Problems

trait VectorTileWriter:
  def extent: TileGrid.Extent
  def encode(layer: MapTileService.Layer, features: TileFeatures): Either[Problems, Vector[Byte]]
  def etag(key: MapTileService.CacheKey): MapTileService.Etag
