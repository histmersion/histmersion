package com.histmersion
package config

import hearth.kindlings.sconfigderivation.ConfigReader
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{movesTo, FeaturePlace}

@movesTo(FeaturePlace.UtilBasemap)
final case class BasemapVectorConfig(
    buildsUrl: BasemapVectorConfig.BuildsUrl,
    url: BasemapVectorConfig.Url,
    build: BasemapVectorConfig.Build,
    maxZoom: BasemapVectorConfig.MaxZoom,
    drop: BasemapVectorConfig.Drop,
    attribution: BasemapVectorConfig.Attribution,
    onDemand: BasemapOnDemandConfig
) derives ConfigReader

object BasemapVectorConfig:
  type BuildsUrl = BuildsUrl.T
  object BuildsUrl extends Newtype[String, Pure]
  type Url = Url.T
  object Url extends Newtype[String, Pure]
  type Build = Build.T
  object Build extends Newtype[String, Pure]
  type MaxZoom = MaxZoom.T
  object MaxZoom extends Newtype[Int, Pure]
  type Drop = Drop.T
  object Drop extends Newtype[String, Pure]
  type Attribution = Attribution.T
  object Attribution extends Newtype[String, Pure]
