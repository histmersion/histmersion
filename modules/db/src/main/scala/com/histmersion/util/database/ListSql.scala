package com.histmersion
package util.database
import com.augustnagro.magnum.*

import java.time.Instant
import com.histmersion.util.database.NewtypeColumns.given
import com.histmersion.lint.{tolerated, LintRule}

private[histmersion] object ListSql:

  final case class Conds(parts: List[(String, Frag)]):
    def all: Frag = parts.map(_._2).joined(sql"")

    def except(name: String): Frag = parts.filterNot(_._1 == name).map(_._2).joined(sql"")

  def anyOf(expr: Frag, vs: List[String]): Frag =
    if vs.isEmpty then sql"" else sql" AND $expr = ANY($vs::text[])"

  def equal(expr: Frag, v: Option[String]): Frag =
    v.fold(sql"")(x => sql" AND $expr = $x")

  def contains(s: String): String =
    "%" + s.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"

  def between(col: Frag, since: Option[Instant], until: Option[Instant]): Frag =
    sql"${since.fold(sql"")(s => sql" AND $col >= ${s.toString}::timestamptz")}${until.fold(sql"")(u =>
        sql" AND $col < ${u.toString}::timestamptz"
      )}"

  @tolerated(LintRule.TotalOrder, "GROUP BY 1: column 1 is unique")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def facetOn(from: Frag, expr: Frag, max: PageSize, count: Frag = sql"count(*)")(using
      DbCon
  ): List[(String, RowCount)] =
    sql"SELECT $expr, $count::int $from AND $expr IS NOT NULL GROUP BY 1 ORDER BY 2 DESC, 1 LIMIT $max"
      .query[(String, Int)]
      .run()
      .toList
      .map((v, n) => (v, RowCount(n)))
