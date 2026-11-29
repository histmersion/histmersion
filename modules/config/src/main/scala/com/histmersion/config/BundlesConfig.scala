package com.histmersion
package config

import hearth.kindlings.sconfigderivation.ConfigReader
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{movesTo, FeaturePlace}

@movesTo(FeaturePlace.UtilDataExchange)
final case class BundlesConfig(dir: BundlesConfig.Dir, staleMinutes: BundlesConfig.StaleMinutes) derives ConfigReader

object BundlesConfig:
  type Dir = Dir.T
  object Dir extends Newtype[String, Pure]
  type StaleMinutes = StaleMinutes.T
  object StaleMinutes extends Newtype[Int, Pure]
