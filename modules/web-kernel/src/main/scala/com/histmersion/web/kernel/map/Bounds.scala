package com.histmersion
package web.kernel.map

final case class Bounds(west: Longitude, south: Latitude, east: Longitude, north: Latitude) derives CanEqual:
  def crossesAntimeridian: Boolean = west.inDegrees > east.inDegrees

  def collapsed: Boolean = west.inDegrees == east.inDegrees || south.inDegrees >= north.inDegrees

  def contains(position: Position): Boolean =
    val longitude = position.longitude.wrapped.inDegrees
    val latitude = position.latitude.inDegrees
    val withinLongitudes =
      if crossesAntimeridian then longitude >= west.inDegrees || longitude <= east.inDegrees
      else longitude >= west.inDegrees && longitude <= east.inDegrees
    withinLongitudes && latitude >= south.inDegrees && latitude <= north.inDegrees

  def halves: Vector[Bounds] =
    if crossesAntimeridian then
      Vector(
        Bounds(west = west, south = south, east = Longitude.east, north = north),
        Bounds(west = Longitude.west, south = south, east = east, north = north)
      )
    else Vector(this)

object Bounds:
  def world: Bounds =
    Bounds(
      west = Longitude.west,
      south = Latitude.degrees(-Latitude.mercatorLimit.inDegrees),
      east = Longitude.east,
      north = Latitude.mercatorLimit
    )
