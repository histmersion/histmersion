package com.histmersion
package domain.library

import com.histmersion.domain.library.sources.{FindingMergeRules, SourceMergeRules, SourcesCarried}
import com.histmersion.util.data.exchange.{CarriedKind, MergeRules}
import com.histmersion.domain.library.sources.referrers.SourceReferrers
import com.histmersion.domain.Creator
import com.histmersion.lint.{tolerated, LintRule}

object LibraryExchange:

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def carried(referrers: SourceReferrers)(using Creator.New): List[CarriedKind] = SourcesCarried.all(referrers)

  val mergeRules: List[MergeRules] = List(SourceMergeRules, FindingMergeRules)
