package com.histmersion
package config

import hearth.kindlings.sconfigderivation.ConfigReader
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{movesTo, FeaturePlace}

@movesTo(FeaturePlace.CatalogueMaptiles)
final case class UiMapTilesSettings(
    maxZoom: UiMapTilesSettings.MaxZoom,
    maxPoints: UiMapTilesSettings.MaxPoints,
    cellPx: UiMapTilesSettings.CellPx,
    cacheMb: UiMapTilesSettings.CacheMb,
    playbackBucketSeconds: UiMapTilesSettings.PlaybackBucketSeconds,
    undatedKeptZoom: UiMapTilesSettings.UndatedKeptZoom
) derives ConfigReader

object UiMapTilesSettings:
  type MaxZoom = MaxZoom.T
  object MaxZoom extends Newtype[Int, Pure]
  type MaxPoints = MaxPoints.T
  object MaxPoints extends Newtype[Int, Pure]
  type CellPx = CellPx.T
  object CellPx extends Newtype[Int, Pure]
  type CacheMb = CacheMb.T
  object CacheMb extends Newtype[Int, Pure]
  type PlaybackBucketSeconds = PlaybackBucketSeconds.T
  object PlaybackBucketSeconds extends Newtype[Double, Pure]
  type UndatedKeptZoom = UndatedKeptZoom.T
  object UndatedKeptZoom extends Newtype[Int, Pure]
