package com.histmersion
package util.data.exchange

import com.histmersion.domain.DeepTime
import com.histmersion.util.database.RangeSql
import com.histmersion.api.catalogue.Year
import com.augustnagro.magnum.{sql, Frag}
import com.histmersion.util.database.given
import com.histmersion.util.database.NewtypeColumns.given
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.Direction, "pending G12 (a domain names only lower places)")
object BundleSql:

  def rangeCols(col: Frag): Frag = sql"$col IS NULL, ${RangeSql.cols(col)}"

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(LintRule.G47Fqn, "pending G47 (no FQN noise)")
  def range(
      isNull: Bundle.RangeIsNull,
      lo: Option[Bundle.RangeLower],
      hi: Option[Bundle.RangeUpper]
  ): Option[com.histmersion.api.exchange.Bundle.Range] =
    Option.when(!isNull.value)(
      com.histmersion.api.exchange.Bundle.Range(
        lo.map(v => Year(v.value)),
        hi.map(v => Year(v.value))
      )
    )

  @tolerated(LintRule.G47Fqn, "pending G47 (no FQN noise)")
  def rangeLiteral(p: Option[com.histmersion.api.exchange.Bundle.Range]): Option[String] =
    p.map(r => RangeSql.bounds(r.start.map(y => y), r.end.map(y => y)))

  @tolerated(LintRule.G47Fqn, "pending G47 (no FQN noise)")
  def rangeOrAll(p: Option[com.histmersion.api.exchange.Bundle.Range]): String =
    RangeSql.bounds(
      p.flatMap(_.start).map(y => y),
      p.flatMap(_.end).map(y => y)
    )

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def where(scope: BundleScope, uid: Frag, clock: Frag): Frag = scope match
    case BundleScope.All       => sql"TRUE"
    case BundleScope.Since(at) => sql"$clock > $at::timestamptz"
    case BundleScope.Uids(us)  =>
      sql"$uid = ANY(${us.map(u => u.toString)}::uuid[])"

  def targetUid(tt: Frag, tid: Frag): Frag =
    sql"""CASE $tt WHEN 'finding' THEN (SELECT uid FROM findings WHERE id = $tid)
                 WHEN 'source'  THEN (SELECT uid FROM sources WHERE citekey = $tid)
                 WHEN 'article' THEN (SELECT uid FROM articles WHERE slug = $tid)
                 WHEN 'event'   THEN (SELECT uid FROM events WHERE id = $tid) END"""
