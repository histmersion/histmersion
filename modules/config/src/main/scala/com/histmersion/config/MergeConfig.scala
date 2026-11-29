package com.histmersion
package config

import hearth.kindlings.sconfigderivation.ConfigReader
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{movesTo, FeaturePlace}

@movesTo(FeaturePlace.UtilDataExchange)
final case class MergeConfig(
    autoMerge: MergeConfig.AutoMerge,
    newAtMost: MergeConfig.NewAtMost,
    minhashSize: MergeConfig.MinhashSize,
    findingNearAtLeast: MergeConfig.FindingNearAtLeast,
    findingWithinKm: MergeConfig.FindingWithinKm,
    weights: MergeWeights,
    placeWithinKm: MergeConfig.PlaceWithinKm = MergeConfig.PlaceWithinKm(5.0),
    placeOverlapAtLeast: MergeConfig.PlaceOverlapAtLeast = MergeConfig.PlaceOverlapAtLeast(0.8),
    applyWaitSeconds: MergeConfig.ApplyWaitSeconds = MergeConfig.ApplyWaitSeconds(20)
) derives ConfigReader

object MergeConfig:
  type AutoMerge = AutoMerge.T
  object AutoMerge extends Newtype[Double, Pure]
  type NewAtMost = NewAtMost.T
  object NewAtMost extends Newtype[Double, Pure]
  type MinhashSize = MinhashSize.T
  object MinhashSize extends Newtype[Int, Pure]
  type FindingNearAtLeast = FindingNearAtLeast.T
  object FindingNearAtLeast extends Newtype[Double, Pure]
  type FindingWithinKm = FindingWithinKm.T
  object FindingWithinKm extends Newtype[Double, Pure]
  type PlaceWithinKm = PlaceWithinKm.T
  object PlaceWithinKm extends Newtype[Double, Pure]
  type PlaceOverlapAtLeast = PlaceOverlapAtLeast.T
  object PlaceOverlapAtLeast extends Newtype[Double, Pure]
  type ApplyWaitSeconds = ApplyWaitSeconds.T
  object ApplyWaitSeconds extends Newtype[Int, Pure]
