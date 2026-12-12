package com.histmersion
package domain.catalogue.maptiles.stored

import domain.catalogue.maptiles.{TileCell, TileFeatures}
import domain.catalogue.places.Place

final private[maptiles] case class TileCellRow(
    key: TileCell.Key,
    x: TileFeatures.X,
    y: TileFeatures.Y,
    count: TileCell.Count,
    low: Option[TileFeatures.Real],
    high: Option[TileFeatures.Real],
    west: Place.Lon,
    south: Place.Lat,
    east: Place.Lon,
    north: Place.Lat,
    undated: TileCell.Count
):
  def cell: TileCell = TileCell(
    key = key,
    x = x,
    y = y,
    count = count,
    low = low,
    high = high,
    west = west,
    south = south,
    east = east,
    north = north,
    undated = undated
  )

object TileCellRow:
  type Tuple = (
      (TileCell.Key, TileFeatures.X, TileFeatures.Y, TileCell.Count),
      (Option[TileFeatures.Real], Option[TileFeatures.Real], Place.Lon, Place.Lat),
      (Place.Lon, Place.Lat, TileCell.Count)
  )

  def fromTuple(t: Tuple): TileCellRow = TileCellRow(
    key = t._1._1,
    x = t._1._2,
    y = t._1._3,
    count = t._1._4,
    low = t._2._1,
    high = t._2._2,
    west = t._2._3,
    south = t._2._4,
    east = t._3._1,
    north = t._3._2,
    undated = t._3._3
  )
