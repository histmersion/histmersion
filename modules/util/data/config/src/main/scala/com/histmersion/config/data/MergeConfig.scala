package com.histmersion
package config.data

import kernel.Newtype
import kernel.boundary.config.NewtypeConfig.given
import util.data.exchange.{Fingerprint, MatchWeights, MergeSettings, MinHash}

import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader}
import io.github.iltotore.iron.constraint.any.Pure
import io.scalaland.chimney.dsl.*
import org.ekrich.config.Config

import java.time.Duration

final case class MergeConfig(
    autoMerge: MatchWeights.Weight,
    newAtMost: MatchWeights.Weight,
    minhashSize: MinHash.Size,
    findingNearAtLeast: Fingerprint.Similarity,
    findingWithinKm: MergeSettings.Km,
    weights: MergeConfig.Weights,
    placeWithinKm: MergeSettings.Km,
    placeOverlapAtLeast: Fingerprint.Similarity,
    applyWaitSeconds: MergeConfig.Wait,
    minhashSeed: MinHash.Seed
) derives ConfigReader:
  def settings: MergeSettings = this.transformInto[MergeSettings]

object MergeConfig:
  type Wait = Wait.T
  object Wait extends Newtype[Int, Pure]:
    private[MergeConfig] def duration(value: Wait): Duration = Duration.ofSeconds(unwrap(value).toLong.max(0L))

  final case class Weights(
      titleFingerprint: MatchWeights.Weight,
      titleMain: MatchWeights.Weight,
      titleSimilar: MatchWeights.Weight,
      titleSimilarAtLeast: Fingerprint.Similarity,
      titleTokens: MatchWeights.Weight,
      titleTokensAtLeast: Fingerprint.Similarity,
      titleDiffers: MatchWeights.Weight,
      authorsSame: MatchWeights.Weight,
      authorsFirst: MatchWeights.Weight,
      authorsOverlap: MatchWeights.Weight,
      authorsDisjoint: MatchWeights.Weight,
      yearEqual: MatchWeights.Weight,
      yearNear: MatchWeights.Weight,
      yearReprint: MatchWeights.Weight,
      yearFar: MatchWeights.Weight,
      venueEqual: MatchWeights.Weight,
      venueDiffers: MatchWeights.Weight,
      bodySame: MatchWeights.Weight,
      bodySameAtLeast: Fingerprint.Similarity,
      bodyEdition: MatchWeights.Weight,
      bodyEditionAtLeast: Fingerprint.Similarity,
      bodyDiffers: MatchWeights.Weight,
      bodyDiffersBelow: Fingerprint.Similarity,
      alias: MatchWeights.Weight
  ) derives ConfigReader

  final case class Block(merge: MergeConfig) derives ConfigReader
  final case class RootConfig(histmersion: Block) derives ConfigReader
  def read(config: Config): Either[ConfigDecodingError, MergeSettings] =
    ConfigReader[RootConfig].from(config.root).map(_.histmersion.merge.settings)

  def waitForRequest(config: Config): Either[ConfigDecodingError, Duration] =
    ConfigReader[RootConfig].from(config.root).map(value => Wait.duration(value.histmersion.merge.applyWaitSeconds))
