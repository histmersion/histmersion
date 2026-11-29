package com.histmersion
package config

import hearth.kindlings.sconfigderivation.ConfigReader
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{movesTo, FeaturePlace}

@movesTo(FeaturePlace.UtilBasemap)
final case class BasemapOnDemandConfig(
    enabled: BasemapOnDemandConfig.Enabled,
    maxZoom: BasemapOnDemandConfig.MaxZoom,
    cacheGb: BasemapOnDemandConfig.CacheGb,
    concurrency: BasemapOnDemandConfig.Concurrency,
    requestsPerSecond: BasemapOnDemandConfig.RequestsPerSecond,
    retryAfterSeconds: BasemapOnDemandConfig.RetryAfterSeconds
) derives ConfigReader

object BasemapOnDemandConfig:
  type Enabled = Enabled.T
  object Enabled extends Newtype[Boolean, Pure]
  type MaxZoom = MaxZoom.T
  object MaxZoom extends Newtype[Int, Pure]
  type CacheGb = CacheGb.T
  object CacheGb extends Newtype[Double, Pure]
  type Concurrency = Concurrency.T
  object Concurrency extends Newtype[Int, Pure]
  type RequestsPerSecond = RequestsPerSecond.T
  object RequestsPerSecond extends Newtype[Double, Pure]
  type RetryAfterSeconds = RetryAfterSeconds.T
  object RetryAfterSeconds extends Newtype[Int, Pure]
