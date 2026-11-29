package com.histmersion
package api

import com.histmersion.api.exchange.PlanMatchKind
import com.histmersion.api.library.Source
import com.histmersion.lint.{movesTo, FeaturePlace}
import com.histmersion.lint.{tolerated, LintRule}

@movesTo(FeaturePlace.Api)
object RegisteredPlanMatches:
  val kind: PlanMatchKind[Source.Match] = Source.Match.Matches
