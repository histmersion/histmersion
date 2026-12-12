package com.histmersion
package domain.catalogue.maptiles

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

final case class TileGrid(
    maximum: TileCoord.Zoom,
    points: TileGrid.MaxPoints,
    pixels: TileGrid.CellPixels,
    extent: TileGrid.Extent
):
  private[catalogue] def units: Int =
    TileGrid.Extent.rawOf(extent) * TileGrid.CellPixels.rawOf(pixels).max(1).min(512) / 512
  private[catalogue] def perSide: Int = (TileGrid.Extent.rawOf(extent) / units.max(1)).max(1)
  private[catalogue] def pointsAt(c: TileCoord): Int =
    if Ordering[TileCoord.Zoom].gteq(c.z, maximum) then Int.MaxValue else TileGrid.MaxPoints.rawOf(points).max(1)

object TileGrid:
  type MaxPoints = MaxPoints.T
  object MaxPoints extends Newtype[Int, Pure]:
    private[catalogue] def lifted(raw: Int): MaxPoints = carry(raw)
    private[catalogue] def rawOf(value: MaxPoints): Int = unwrap(value)

  type CellPixels = CellPixels.T
  object CellPixels extends Newtype[Int, Pure]:
    private[catalogue] def rawOf(value: CellPixels): Int = unwrap(value)

  type Extent = Extent.T
  object Extent extends Newtype[Int, Pure]:
    private[catalogue] def lifted(raw: Int): Extent = carry(raw)
    private[catalogue] def rawOf(value: Extent): Int = unwrap(value)
