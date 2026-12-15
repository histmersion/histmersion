package com.histmersion
package domain.media.links

import util.data.exchange.{Kind, MergeRule}

object AssetLinkMergeRules:
  def rule: MergeRule = MergeRule(Kind.AssetLink, None, MergeRule.Referable.No, MergeRule.Planning.Inactive)
