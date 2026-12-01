package com.histmersion
package domain.research.articles

import com.histmersion.api.exchange.Bundle
import com.augustnagro.magnum.{sql, Frag}

import com.histmersion.domain.research.ResearchPlan
import com.histmersion.util.data.DataOwner
import com.histmersion.util.data.exchange.{MergeRules, PlanRules}
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.Layer, "pending G7 (separate types per layer)")
private[research] object ArticleMergeRules extends MergeRules:

  val owner: DataOwner = DataOwner("research")
  val kind: Bundle.Kind = Bundle.Kind.Article
  override val ledgerLabel: Option[Frag] = Some(sql"SELECT slug FROM articles WHERE uid = l.local_uid")
  override val referable: Boolean = true
  override val planning: Option[PlanRules] = Some(ResearchPlan)
