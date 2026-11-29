package com.histmersion
package web.map

import com.histmersion.api.instance.{MapStartConfig, MapStartMode}

import scala.util.Try
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.web.Store
import com.histmersion.lint.{tolerated, LintRule}

object MapStart:
  type Encoded = Encoded.T
  object Encoded extends Newtype[String, Pure]

  val StorageKey = "histmersion.mapView"

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def encode(at: LatLon, zoom: MapSurface.Zoom): Encoded =
    Encoded(s"${round(at.lat.value, 5)},${round(at.lon.value, 5)},${round(zoom.value, 2)}")

  private def round(v: Double, places: Int): String =
    BigDecimal(v).setScale(places, BigDecimal.RoundingMode.HALF_UP).bigDecimal.stripTrailingZeros.toPlainString

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def decode(s: Encoded): Option[(LatLon, MapSurface.Zoom)] =
    Option(s.value).map(_.split(',').map(_.trim).toList).collect { case List(a, b, c) => (a, b, c) }.flatMap {
      (a, b, c) =>
        for
          lat <- a.toDoubleOption.filter(v => v >= -90 && v <= 90)
          lon <- b.toDoubleOption.filter(v => v >= -180 && v <= 180)
          zoom <- c.toDoubleOption.filter(v => v >= 0 && v <= 22)
        yield (LatLon(LatLon.Lat(lat), LatLon.Lon(lon)), MapSurface.Zoom(zoom))
    }

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def initial(cfg: MapStartConfig, stored: Option[Encoded]): (LatLon, MapSurface.Zoom) =
    val place = (LatLon(LatLon.Lat(cfg.lat.value), LatLon.Lon(cfg.lon.value)), MapSurface.Zoom(cfg.zoom.value))
    MapStartMode.parse(cfg.mode) match
      case MapStartMode.Last  => stored.flatMap(decode).getOrElse(place)
      case MapStartMode.Place => place

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def remember(cfg: MapStartConfig, at: LatLon, zoom: MapSurface.Zoom): Unit =
    if MapStartMode.parse(cfg.mode) == MapStartMode.Last then
      val _ = Try(Store.Browser.put(StorageKey, encode(at, zoom).value))
