package com.histmersion
package web.kernel.map

final case class Position(latitude: Latitude, longitude: Longitude) derives CanEqual:
  def wrapped: Position = Position(latitude, longitude.wrapped)

object Position:
  def degrees(latitude: Double, longitude: Double): Position =
    Position(Latitude.degrees(latitude), Longitude.degrees(longitude))
