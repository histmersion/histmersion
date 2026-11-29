package com.histmersion
package domain.research

import com.histmersion.domain.research.articles.ArticlesData
import com.histmersion.util.data.{DataContribution, DataOwner, OwnedTable}
import com.histmersion.util.data.checks.CheckRule
import com.histmersion.util.data.diagnostics.DataFigures
import com.histmersion.util.data.exchange.{CarriedKind, MergeRules}
import com.histmersion.util.data.mirror.MirrorPlacement
import com.augustnagro.magnum.DbCon
import com.histmersion.util.data.mirror.Mirror
import com.histmersion.lint.{tolerated, LintRule}

object ResearchData extends DataContribution:
  val owner: DataOwner = DataOwner("research")

  val tables: List[OwnedTable] = OwnedTable.all(
    "articles",
    "article_aliases",
    "article_critique_reasons",
    "article_links",
    "article_versions",
    "review_ledgers"
  )

  override val carried: List[CarriedKind] = ResearchExchange.carried

  override val mergeRules: List[MergeRules] = ResearchExchange.mergeRules

  val ArticleNotes: Mirror.Records = Mirror.Records("articles")

  override val mirror: List[Mirror.Export] = List(new Mirror.Export:
    @tolerated(LintRule.G47Self, "pending G47 (no FQN noise)")
    val owner: DataOwner = ResearchData.owner
    val records: Mirror.Records = ArticleNotes
    val placement: MirrorPlacement = MirrorPlacement.ArticleFiles)

  override val checks: List[CheckRule] = ArticlesData.checks(owner)

  def figures(using DbCon): DataFigures = DataFigures(ArticlesData.figures)
