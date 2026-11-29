package com.histmersion
package config

import hearth.kindlings.sconfigderivation.ConfigReader
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{movesTo, FeaturePlace}

@movesTo(FeaturePlace.AutomationManagers)
final case class SimpleManagerConfig(maxRuns: SimpleManagerConfig.MaxRuns) derives ConfigReader

object SimpleManagerConfig:
  type MaxRuns = MaxRuns.T
  object MaxRuns extends Newtype[Int, Pure]
