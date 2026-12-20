package com.histmersion
package web.kernel.map

import java.math.{BigDecimal, RoundingMode}

final case class Camera(centre: Position, zoom: Zoom) derives CanEqual:
  def written: String =
    val latitude = Camera.rounded(centre.latitude.inDegrees, 5)
    val longitude = Camera.rounded(centre.longitude.inDegrees, 5)
    s"$latitude,$longitude,${Camera.rounded(zoom.inLevels, 2)}"

object Camera:
  private def rounded(value: Double, places: Int): String =
    BigDecimal(value).setScale(places, RoundingMode.HALF_UP).stripTrailingZeros.toPlainString

  def read(text: String): Option[Camera] =
    text.split(',').toVector match
      case Vector(latitude, longitude, zoom) =>
        for
          latitude <- Latitude.read(latitude)
          longitude <- Longitude.read(longitude)
          zoom <- Zoom.read(zoom)
        yield Camera(Position(latitude, longitude), zoom)
      case _ => None
