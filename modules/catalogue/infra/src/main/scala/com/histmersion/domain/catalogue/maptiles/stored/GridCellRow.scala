package com.histmersion
package domain.catalogue.maptiles.stored

import domain.catalogue.maptiles.{GridCell, TileCell, TileFeatures}
import domain.catalogue.places.Place

final private[maptiles] case class GridCellRow(
    column: GridCell.Index,
    row: GridCell.Index,
    count: TileCell.Count,
    duplicates: TileCell.Count,
    x: GridCell.Sum,
    y: GridCell.Sum,
    duplicateX: GridCell.Sum,
    duplicateY: GridCell.Sum,
    low: Option[TileFeatures.Real],
    high: Option[TileFeatures.Real],
    west: Place.Lon,
    south: Place.Lat,
    east: Place.Lon,
    north: Place.Lat,
    one: TileCell.Key
):
  def cell: GridCell = GridCell(
    column = column,
    row = row,
    count = count,
    duplicates = duplicates,
    x = x,
    y = y,
    duplicateX = duplicateX,
    duplicateY = duplicateY,
    low = low,
    high = high,
    west = west,
    south = south,
    east = east,
    north = north,
    one = one
  )

object GridCellRow:
  type Tuple = (
      (GridCell.Index, GridCell.Index, TileCell.Count, TileCell.Count),
      (GridCell.Sum, GridCell.Sum, GridCell.Sum, GridCell.Sum),
      (Option[TileFeatures.Real], Option[TileFeatures.Real], Place.Lon, Place.Lat),
      (Place.Lon, Place.Lat, TileCell.Key)
  )

  def fromTuple(t: Tuple): GridCellRow = GridCellRow(
    column = t._1._1,
    row = t._1._2,
    count = t._1._3,
    duplicates = t._1._4,
    x = t._2._1,
    y = t._2._2,
    duplicateX = t._2._3,
    duplicateY = t._2._4,
    low = t._3._1,
    high = t._3._2,
    west = t._3._3,
    south = t._3._4,
    east = t._4._1,
    north = t._4._2,
    one = t._4._3
  )
