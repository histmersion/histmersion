package com.histmersion
package domain.catalogue.maptiles

import domain.catalogue.places.Place
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import scala.math.{atan, cos, log, sinh, tan, toDegrees, toRadians, Pi}

final case class TileCoord private (z: TileCoord.Zoom, x: TileCoord.Column, y: TileCoord.Row):
  private[catalogue] def side: Long = 1L << TileCoord.Zoom.rawOf(z)

  private[catalogue] def bounds: (Double, Double, Double, Double) =
    val column = TileCoord.Column.rawOf(x)
    val row = TileCoord.Row.rawOf(y)
    val n = side.toDouble
    (
      column / n * 360 - 180,
      TileCoord.latitude((row + 1) / n),
      (column + 1) / n * 360 - 180,
      TileCoord.latitude(row / n)
    )

  private[catalogue] def units(lat: Place.Lat, lon: Place.Lon, extent: TileGrid.Extent): (Double, Double) =
    val (mx, my) = TileCoord.mercator(lat, lon)
    val size = TileGrid.Extent.rawOf(extent)
    ((mx * side - TileCoord.Column.rawOf(x)) * size, (my * side - TileCoord.Row.rawOf(y)) * size)

object TileCoord:
  type Zoom = Zoom.T
  object Zoom extends Newtype[Int, Pure]:
    private[catalogue] def lifted(raw: Int): Zoom = carry(raw)
    private[catalogue] def rawOf(value: Zoom): Int = unwrap(value)

  type Column = Column.T
  object Column extends Newtype[Long, Pure]:
    private[catalogue] def lifted(raw: Long): Column = carry(raw)
    private[catalogue] def rawOf(value: Column): Long = unwrap(value)

  type Row = Row.T
  object Row extends Newtype[Long, Pure]:
    private[catalogue] def lifted(raw: Long): Row = carry(raw)
    private[catalogue] def rawOf(value: Row): Long = unwrap(value)

  def of(z: Zoom, x: Column, y: Row, maximum: Zoom): Either[MapTileService.Problem, TileCoord] =
    val zoom = Zoom.rawOf(z)
    if zoom < 0 || zoom > Zoom.rawOf(maximum).min(22) then
      Left(MapTileService.Problem.ZoomWithin(zoom = z, maximum = maximum))
    else if Column.rawOf(x) < 0 || Row.rawOf(y) < 0 || Column.rawOf(x) >= (1L << zoom) || Row.rawOf(y) >= (1L << zoom)
    then Left(MapTileService.Problem.TileWithin(x, y, z))
    else Right(new TileCoord(z, x, y))

  private[catalogue] def maximumLatitude: Double = 85.0511287798

  private[catalogue] def latitude(unit: Double): Double =
    toDegrees(atan(sinh(Pi * (1 - 2 * unit))))

  private[catalogue] def mercator(lat: Place.Lat, lon: Place.Lon): (Double, Double) =
    val angle = toRadians(Place.Lat.rawOf(lat).max(-maximumLatitude).min(maximumLatitude))
    def held(value: Double): Double = value.max(0).min(0.99999999999)
    (
      held((Place.Lon.rawOf(lon) + 180) / 360),
      held((1 - log(tan(angle) + 1 / cos(angle)) / Pi) / 2)
    )
