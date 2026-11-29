package com.histmersion
package web.library

import com.histmersion.api.library.{Edge, NeighborRow}
import com.histmersion.api.research.Article
import com.histmersion.lint.{tolerated, LintRule}

final case class CitationCounts(cites: Int, answers: Int, articles: Int)

object CitationCounts:

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def answering(r: NeighborRow): Boolean =
    val kind = Edge.Kind.wireOf(r.kind).value
    (r.direction.value == "in" && Article.Coverage.DisagreementKinds.exists(
      _.value == kind
    ) && kind != "superseded_by") ||
    (r.direction.value == "in" && kind == "supersedes") ||
    (r.direction.value == "out" && kind == "superseded_by")

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def of(rows: List[NeighborRow], citingArticles: Int): CitationCounts =
    CitationCounts(
      cites = rows.count(_.direction.value == "out"),
      answers = rows.filter(answering).map(_.citekey).distinct.size,
      articles = citingArticles
    )
