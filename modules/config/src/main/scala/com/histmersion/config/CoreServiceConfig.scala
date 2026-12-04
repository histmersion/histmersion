package com.histmersion
package config

import hearth.kindlings.sconfigderivation.ConfigReader
import com.histmersion.lint.{movesTo, FeaturePlace}
import com.histmersion.lint.{tolerated, LintRule}

@movesTo(FeaturePlace.LibraryAcquisition)
final case class CoreServiceConfig(
    url: ServiceUrl,
    apiKey: ApiKey,
    perMinute: ItemCount,
    dailyTokens: TokenCount,
    searchDailyTokens: TokenCount,
    lookupCost: TokenCount,
    searchCost: TokenCount,
    exhaustedPauseSeconds: Seconds,
    maxWaitSeconds: Seconds,
    apiDownloads: ItemCount = ItemCount(2)
) derives ConfigReader:
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def key: Option[ApiKey] = Option(apiKey.value: String).map(_.trim).filter(_.nonEmpty).map(ApiKey(_))
