package com.histmersion
package server.agents

import com.augustnagro.magnum.*

import javax.sql.DataSource
import com.histmersion.lint.{tolerated, LintRule}

object CorpusSnapshot:

  val Tables: List[String] = List(
    "sources",
    "findings",
    "edges",
    "unresolved_edges",
    "assessments",
    "articles",
    "article_versions",
    "article_links",
    "queue_items",
    "approvals",
    "goals",
    "goal_links",
    "review_ledgers"
  )

  @tolerated(LintRule.G58Raw, "pending G58 (SQL text only through the codecs)")
  def of(ds: DataSource): Map[String, String] =
    connect(ds):
      Tables.map { t =>
        t -> sql"SELECT coalesce(md5(string_agg(x::text, '|' ORDER BY x::text)), '') || ':' || count(*) FROM ${SqlLiteral(t)} x"
          .query[String]
          .run()
          .head
      }.toMap
