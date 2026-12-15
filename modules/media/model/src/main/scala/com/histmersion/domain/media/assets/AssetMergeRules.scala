package com.histmersion
package domain.media.assets

import util.data.exchange.{Kind, MergeRule}
import util.database.Schema

object AssetMergeRules:
  def rule: MergeRule = MergeRule(
    Kind.Asset,
    Some(MergeRule.Label(Schema.Table("assets"), Schema.Column("name"))),
    MergeRule.Referable.Yes,
    MergeRule.Planning.Active
  )
