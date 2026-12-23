package com.histmersion
package domain.catalogue.maptiles.stored

import domain.catalogue.maptiles.{MapTileService, SiteWindow, TileCell, TileCoord, TileFeatures}
import domain.catalogue.places.Place

import io.scalaland.chimney.dsl.*

final private[maptiles] case class SiteTileRow(
    id: TileCell.Key,
    lon: Place.Lon,
    lat: Place.Lat,
    span: SiteWindow.Span,
    modern: Place.Properties.Modern,
    siteType: Option[TileFeatures.Text],
    middle: Option[TileFeatures.Real],
    undated: Boolean,
    unitX: TileFeatures.Real,
    unitY: TileFeatures.Real
):
  def projection: TileCell.Projection = this
    .into[TileCell.Projection]
    .withFieldRenamed(_.unitX, _.x)
    .withFieldRenamed(_.unitY, _.y)
    .transform
  def within(c: TileCoord): Boolean = c.contains(horizontal = unitX, vertical = unitY)
  def needsEvidence: Boolean = span.undated && modern == Place.Properties.Modern.Absent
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
      (Option[SiteWindow.Edge], Option[SiteWindow.Edge], Boolean, Option[TileFeatures.Text]),
      (Option[TileFeatures.Real], Boolean),
      (TileFeatures.Real, TileFeatures.Real)
  )
  def fromTuple(t: Tuple): SiteTileRow = SiteTileRow(
    id = t._1._1,
    lon = t._1._2,
    lat = t._1._3,
    span = SiteWindow.Span(start = t._2._1, end = t._2._2),
    modern = if t._2._3 then Place.Properties.Modern.Present else Place.Properties.Modern.Absent,
    siteType = t._2._4,
    middle = t._3._1,
    undated = t._3._2,
    unitX = t._4._1,
    unitY = t._4._2
  )
