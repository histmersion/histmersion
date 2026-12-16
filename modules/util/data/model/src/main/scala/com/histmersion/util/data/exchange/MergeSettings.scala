package com.histmersion
package util.data.exchange

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

final case class MergeSettings(
    autoMerge: MatchWeights.Weight,
    newAtMost: MatchWeights.Weight,
    minhashSize: MinHash.Size,
    findingNearAtLeast: Fingerprint.Similarity,
    findingWithinKm: MergeSettings.Km,
    weights: MatchWeights,
    placeWithinKm: MergeSettings.Km,
    placeOverlapAtLeast: Fingerprint.Similarity,
    minhashSeed: MinHash.Seed
) derives CanEqual

object MergeSettings:
  type Km = Km.T
  object Km extends Newtype[Double, Pure]
