package com.histmersion
package domain.catalogue.maptiles

import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}

final private[maptiles] case class TileGrid private (
    maxZoom: TileGrid.MaxZoom,
    maxPoints: TileGrid.MaxPoints,
    cellUnits: TileGrid.CellUnits
):
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def pointsAt(c: TileCoord): TileGrid.MaxPoints =
    if c.z.value >= maxZoom.value then TileGrid.MaxPoints(Int.MaxValue) else maxPoints

private[maptiles] object TileGrid:
  type TilePx = TilePxValue
  type TilePxValue = TilePxValue.T
  object TilePxValue extends Newtype[Int, Pure]

  type MaxZoom = MaxZoom.T
  object MaxZoom extends Newtype[Int, Pure]
  type MaxPoints = MaxPoints.T
  object MaxPoints extends Newtype[Int, Pure]
  type CellPx = CellPx.T
  object CellPx extends Newtype[Int, Pure]
  type CellUnits = CellUnits.T
  object CellUnits extends Newtype[Int, Pure]

  val TilePx: TilePx = TilePxValue(512)

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def of(maxZoom: MaxZoom, maxPoints: MaxPoints, cellPx: CellPx): TileGrid =
    val px = cellPx.value.max(1).min(TilePx.value)
    new TileGrid(
      MaxZoom(maxZoom.value.max(0).min(22)),
      MaxPoints(maxPoints.value.max(1)),
      CellUnits(TileCoord.Extent.value * px / TilePx.value)
    )
