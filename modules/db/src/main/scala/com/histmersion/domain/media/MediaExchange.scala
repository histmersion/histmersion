package com.histmersion
package domain.media

import com.histmersion.domain.media.assets.{AssetMergeRules, AssetsCarried}
import com.histmersion.domain.media.links.{AssetLinkMergeRules, AssetLinksCarried}
import com.histmersion.util.data.exchange.{CarriedKind, MergeRules}

object MediaExchange:

  val carried: List[CarriedKind] = List(AssetsCarried, AssetLinksCarried.assetLinks)

  val mergeRules: List[MergeRules] = List(AssetMergeRules, AssetLinkMergeRules)
