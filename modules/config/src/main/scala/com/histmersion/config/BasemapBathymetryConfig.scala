package com.histmersion
package config

import hearth.kindlings.sconfigderivation.ConfigReader
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{movesTo, FeaturePlace}

@movesTo(FeaturePlace.UtilBasemap)
final case class BasemapBathymetryConfig(
    url: BasemapBathymetryConfig.Url,
    maxZoom: BasemapGebcoConfig.MaxZoom,
    requestGapMs: BasemapBathymetryConfig.RequestGapMs,
    attribution: BasemapBathymetryConfig.Attribution,
    onDemand: BasemapOnDemandConfig,
    source: SeaFloorSource,
    gebco: BasemapGebcoConfig
) derives ConfigReader:
  def extractMaxZoom: BasemapGebcoConfig.MaxZoom = source match
    case SeaFloorSource.Etopo1 => maxZoom
    case SeaFloorSource.Gebco  => gebco.maxZoom

object BasemapBathymetryConfig:

  type Url = Url.T
  object Url extends Newtype[String, Pure]
  type RequestGapMs = RequestGapMs.T
  object RequestGapMs extends Newtype[Int, Pure]
  type Attribution = Attribution.T
  object Attribution extends Newtype[String, Pure]
