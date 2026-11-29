package com.histmersion
package config

import hearth.kindlings.sconfigderivation.ConfigReader
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{movesTo, FeaturePlace}
import com.histmersion.lint.{tolerated, LintRule}

@movesTo(FeaturePlace.Config)
final case class InitConfig(auto: InitConfig.Auto, dataDir: InitConfig.DataDir, fetchSources: InitConfig.FetchSources)
    derives ConfigReader:
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def sources: List[InitConfig.FetchSource] = Option(fetchSources.value).toList
    .flatMap(_.split(",").toList)
    .map(_.trim)
    .filter(_.nonEmpty)
    .distinct
    .map(InitConfig.FetchSource(_))

object InitConfig:
  type FetchSource = FetchSource.T
  object FetchSource extends Newtype[String, Pure]

  type Auto = Auto.T
  object Auto extends Newtype[Boolean, Pure]
  type DataDir = DataDir.T
  object DataDir extends Newtype[String, Pure]
  type FetchSources = FetchSources.T
  object FetchSources extends Newtype[String, Pure]
