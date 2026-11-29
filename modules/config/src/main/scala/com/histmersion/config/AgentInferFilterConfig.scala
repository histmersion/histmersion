package com.histmersion
package config

import hearth.kindlings.sconfigderivation.ConfigReader
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{movesTo, FeaturePlace}

@movesTo(FeaturePlace.ResearchWorkflows)
final case class AgentInferFilterConfig(
    minHits: AgentInferFilterConfig.MinHits,
    maxHits: AgentInferFilterConfig.MaxHits,
    minCitedShare: AgentInferFilterConfig.MinCitedShare,
    sample: AgentInferFilterConfig.Sample
) derives ConfigReader

object AgentInferFilterConfig:
  type MinHits = MinHits.T
  object MinHits extends Newtype[Int, Pure]
  type MaxHits = MaxHits.T
  object MaxHits extends Newtype[Int, Pure]
  type MinCitedShare = MinCitedShare.T
  object MinCitedShare extends Newtype[Double, Pure]
  type Sample = Sample.T
  object Sample extends Newtype[Int, Pure]
