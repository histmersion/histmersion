package com.histmersion
package domain.catalogue.maptiles.stored

import domain.catalogue.maptiles.{MapTileService, TileCell, TileCoord, TileFeatures}
import domain.catalogue.places.Place

import io.scalaland.chimney.dsl.*

final private[maptiles] case class SiteTileRow(
    id: TileCell.Key,
    lon: Place.Lon,
    lat: Place.Lat,
    period: TileFeatures.Text,
    modern: TileFeatures.Text,
    siteType: Option[TileFeatures.Text],
    middle: Option[TileFeatures.Real],
    undated: Boolean,
    included: Boolean,
    unitX: TileFeatures.Real,
    unitY: TileFeatures.Real
):
  def projection: TileCell.Projection = this
    .into[TileCell.Projection]
    .withFieldRenamed(_.unitX, _.x)
    .withFieldRenamed(_.unitY, _.y)
    .transform
  def within(c: TileCoord): Boolean = c.contains(horizontal = unitX, vertical = unitY)
  def candidate: TileCell.Candidate = this
    .into[TileCell.Candidate]
    .withFieldRenamed(_.id, _.key)
    .withFieldConst(_.properties, Vector.empty)
    .withFieldComputed(_.projection, row => Some(row.projection))
    .withFieldComputed(
      _.undated,
      row => if row.undated then MapTileService.Undated.Include else MapTileService.Undated.Exclude
    )
    .transform

private[maptiles] object SiteTileRow:
  type Tuple = (
      (TileCell.Key, Place.Lon, Place.Lat),
      (TileFeatures.Text, TileFeatures.Text, Option[TileFeatures.Text]),
      (Option[TileFeatures.Real], Boolean, Boolean),
      (TileFeatures.Real, TileFeatures.Real)
  )
  def fromTuple(t: Tuple): SiteTileRow = SiteTileRow(
    id = t._1._1,
    lon = t._1._2,
    lat = t._1._3,
    period = t._2._1,
    modern = t._2._2,
    siteType = t._2._3,
    middle = t._3._1,
    undated = t._3._2,
    included = t._3._3,
    unitX = t._4._1,
    unitY = t._4._2
  )
