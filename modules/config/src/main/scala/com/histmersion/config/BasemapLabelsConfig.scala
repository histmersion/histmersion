package com.histmersion
package config

import hearth.kindlings.sconfigderivation.ConfigReader
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{movesTo, FeaturePlace}
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.FileSystem, "pending G23 (files only through util.storage)")
@movesTo(FeaturePlace.UtilBasemap)
final case class BasemapLabelsConfig(
    url: BasemapLabelsConfig.Url,
    files: List[BasemapLabelsConfig.Files],
    maxZoom: BasemapLabelsConfig.MaxZoom,
    language: BasemapLabelsConfig.Language,
    attribution: BasemapLabelsConfig.Attribution
) derives ConfigReader

object BasemapLabelsConfig:
  type Url = Url.T
  object Url extends Newtype[String, Pure]
  type Files = Files.T
  object Files extends Newtype[String, Pure]
  type MaxZoom = MaxZoom.T
  object MaxZoom extends Newtype[Int, Pure]
  type Language = Language.T
  object Language extends Newtype[String, Pure]
  type Attribution = Attribution.T
  object Attribution extends Newtype[String, Pure]
