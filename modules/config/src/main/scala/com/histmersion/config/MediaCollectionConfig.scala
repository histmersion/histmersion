package com.histmersion
package config

import hearth.kindlings.sconfigderivation.ConfigReader
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{movesTo, FeaturePlace}
import com.histmersion.lint.{tolerated, LintRule}
import com.histmersion.domain.Licence

@movesTo(FeaturePlace.Media)
final case class MediaCollectionConfig(
    enabled: MediaCollectionConfig.Enabled,
    apiUrl: MediaCollectionConfig.ApiUrl,
    imageUrl: MediaCollectionConfig.ImageUrl,
    candidates: MediaCollectionConfig.Candidates,
    perPlace: MediaCollectionConfig.PerPlace,
    requestIntervalMs: MediaCollectionConfig.RequestIntervalMs,
    displayPx: MediaCollectionConfig.DisplayPx,
    maxYear: MediaCollectionConfig.MaxYear,
    licences: MediaCollectionConfig.Licences,
    refusalBackoffSeconds: MediaCollectionConfig.RefusalBackoffSeconds =
      MediaCollectionConfig.RefusalBackoffSeconds(""),
    excludeProviders: MediaCollectionConfig.ExcludeProviders = MediaCollectionConfig.ExcludeProviders(""),
    excludeDataProviders: MediaCollectionConfig.ExcludeDataProviders = MediaCollectionConfig.ExcludeDataProviders(""),
    excludeTypes: MediaCollectionConfig.ExcludeTypes = MediaCollectionConfig.ExcludeTypes("")
) derives ConfigReader:
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def refusalBackoffMs: List[MediaCollectionConfig.RefusalBackoffMs] =
    Option(refusalBackoffSeconds).toList
      .flatMap(_.value.split(","))
      .map(_.trim)
      .flatMap(_.toLongOption)
      .filter(_ > 0)
      .map(ms => MediaCollectionConfig.RefusalBackoffMs(ms * 1000))

object MediaCollectionConfig:
  type RefusalBackoffMs = RefusalBackoffMs.T
  object RefusalBackoffMs extends Newtype[Long, Pure]

  type Enabled = Enabled.T
  object Enabled extends Newtype[Boolean, Pure]
  type ApiUrl = ApiUrl.T
  object ApiUrl extends Newtype[String, Pure]
  type ImageUrl = ImageUrl.T
  object ImageUrl extends Newtype[String, Pure]
  type Candidates = Candidates.T
  object Candidates extends Newtype[Int, Pure]
  type PerPlace = PerPlace.T
  object PerPlace extends Newtype[Int, Pure]
  type RequestIntervalMs = RequestIntervalMs.T
  object RequestIntervalMs extends Newtype[Int, Pure]
  type DisplayPx = DisplayPx.T
  object DisplayPx extends Newtype[Int, Pure]
  type MaxYear = MaxYear.T
  object MaxYear extends Newtype[Int, Pure]
  export Licence.AllowList as Licences
  type RefusalBackoffSeconds = RefusalBackoffSeconds.T
  object RefusalBackoffSeconds extends Newtype[String, Pure]
  type ExcludeProviders = ExcludeProviders.T
  object ExcludeProviders extends Newtype[String, Pure]
  type ExcludeDataProviders = ExcludeDataProviders.T
  object ExcludeDataProviders extends Newtype[String, Pure]
  type ExcludeTypes = ExcludeTypes.T
  object ExcludeTypes extends Newtype[String, Pure]
