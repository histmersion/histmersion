package com.histmersion
package config

import hearth.kindlings.sconfigderivation.ConfigReader
import com.histmersion.lint.{movesTo, FeaturePlace}

@movesTo(FeaturePlace.ResearchWorkflows)
final case class ResearchManagersConfig(review: ReviewManagerConfig) derives ConfigReader
