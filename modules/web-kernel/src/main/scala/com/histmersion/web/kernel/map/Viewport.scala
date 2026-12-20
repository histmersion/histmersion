package com.histmersion
package web.kernel.map

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import scala.math.{floor, max, min, pow}

final case class Viewport(camera: Camera, width: Viewport.Pixels, height: Viewport.Pixels) derives CanEqual:
  private def worldPixels: Double = Viewport.tilePixels * pow(2.0, camera.zoom.inLevels)

  def bounds: Bounds =
    val world = worldPixels
    val centreEast = Tile.eastward(camera.centre.longitude)
    val centreSouth = Tile.southward(camera.centre.latitude)
    val halfAcross = width.inPixels / 2.0 / world
    val halfDown = height.inPixels / 2.0 / world
    val spansWorld = halfAcross * 2.0 >= 1.0
    Bounds(
      west = if spansWorld then Longitude.west else Tile.longitudeAt(centreEast - halfAcross).wrapped,
      south = Tile.latitudeAt(min(1.0, centreSouth + halfDown)),
      east = if spansWorld then Longitude.east else Tile.longitudeAt(centreEast + halfAcross).wrapped,
      north = Tile.latitudeAt(max(0.0, centreSouth - halfDown))
    )

  def tiles(deepest: Tile.Level): Vector[Tile] = Tile.covering(bounds, camera.zoom.tileLevel(deepest))

  def project(position: Position): ScreenPoint =
    val delta = Tile.eastward(position.longitude) - Tile.eastward(camera.centre.longitude)
    val nearest = delta - floor(delta + 0.5)
    ScreenPoint.at(
      x = width.inPixels / 2 + nearest * worldPixels,
      y =
        height.inPixels / 2 + (Tile.southward(position.latitude) - Tile.southward(camera.centre.latitude)) * worldPixels
    )

  def unproject(point: ScreenPoint): Position = Position(
    Tile.latitudeAt(Tile.southward(camera.centre.latitude) + (point.y.number - height.inPixels / 2) / worldPixels),
    Tile
      .longitudeAt(Tile.eastward(camera.centre.longitude) + (point.x.number - width.inPixels / 2) / worldPixels)
      .wrapped
  )

object Viewport:
  private def tilePixels: Double = 512.0

  type Pixels = Pixels.T
  object Pixels extends Newtype[Double, Pure]:
    def of(value: Double): Pixels = carry(max(0.0, value))
    extension (pixels: Pixels) def inPixels: Double = unwrap(pixels)
