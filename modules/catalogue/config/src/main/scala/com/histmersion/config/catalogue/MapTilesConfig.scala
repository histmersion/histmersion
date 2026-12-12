package com.histmersion
package config.catalogue

import kernel.Newtype
import kernel.boundary.config.NewtypeConfig.given

import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader}
import io.github.iltotore.iron.constraint.any.Pure
import org.ekrich.config.Config

final case class MapTilesConfig(
    maxZoom: MapTilesConfig.Zoom,
    maxPoints: MapTilesConfig.Points,
    cellPx: MapTilesConfig.Pixels,
    cacheMb: MapTilesConfig.Megabytes,
    undatedKeptZoom: MapTilesConfig.Zoom
) derives ConfigReader

object MapTilesConfig:
  type Zoom = Zoom.T
  object Zoom extends Newtype[Int, Pure]
  type Points = Points.T
  object Points extends Newtype[Int, Pure]
  type Pixels = Pixels.T
  object Pixels extends Newtype[Int, Pure]
  type Megabytes = Megabytes.T
  object Megabytes extends Newtype[Long, Pure]

  def settings(config: Config): Either[ConfigDecodingError, MapTilesConfig] =
    ConfigReader[MapTilesConfig].from(config.getValue("histmersion.ui.map-tiles"))
