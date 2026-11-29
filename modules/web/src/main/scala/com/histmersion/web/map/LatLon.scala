package com.histmersion
package web.map

import org.scalajs.dom

import scala.scalajs.js
import com.histmersion.api.Geo

final case class LatLon(lat: LatLon.Lat, lon: LatLon.Lon) derives CanEqual

object LatLon:
  export Geo.{Latitude as Lat, Longitude as Lon}
