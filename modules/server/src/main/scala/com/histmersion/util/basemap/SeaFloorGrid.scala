package com.histmersion
package util.basemap

import io.github.iltotore.iron.constraint.any.Pure

enum SeaFloorGrid(val wire: SeaFloorGrid.Wire):
  case Etopo1 extends SeaFloorGrid(SeaFloorGrid.Wire("etopo1"))

  case Gebco extends SeaFloorGrid(SeaFloorGrid.Wire("gebco"))

object SeaFloorGrid:
  type Wire = Wire.T
  object Wire extends Newtype[String, Pure]
