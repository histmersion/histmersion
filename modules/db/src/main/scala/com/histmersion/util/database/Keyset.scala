package com.histmersion
package util.database
import com.augustnagro.magnum.*
import com.histmersion.util.database.NewtypeColumns.given
import com.histmersion.api.Paging
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{atBoundary, BoundaryKind}
import com.histmersion.lint.{tolerated, LintRule}

@atBoundary(BoundaryKind.Sql, "builds the keyset-paging SQL for newest-first lists")
private[histmersion] object Keyset:
  type State = State.T
  object State extends Newtype[String, Pure]

  final case class Table(name: Frag, alias: Frag, prefix: Frag)

  object Table:
    def apply(name: Frag): Table = Table(name, sql"", sql"")

  @tolerated(LintRule.TotalOrder, "created_at, then id, the key, behind the caller's alias")
  def orderBy(alias: Frag): Frag =
    sql" ORDER BY ${alias}created_at DESC, ${alias}id DESC"

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def olderThan[C](table: Table, cursor: C)(using DbCodec[C]): Frag =
    sql" AND (${table.prefix}created_at, ${table.prefix}id) < (SELECT created_at, id FROM ${table.name} WHERE id = $cursor)"

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def atOrNewer[C](table: Table, cursor: C)(using DbCodec[C]): Frag =
    sql" AND (${table.prefix}created_at, ${table.prefix}id) >= (SELECT created_at, id FROM ${table.name} WHERE id = $cursor)"

  def existsOn[C](table: Frag, cursor: C)(using DbCodec[C], DbCon): Boolean =
    sql"SELECT 1 FROM $table WHERE id = $cursor".query[Int].run().nonEmpty

  @tolerated(LintRule.G45Boundary, "pending G45 (boundaries lift type classes instead of hand .value)")
  def countsOn(from: Frag, stateCol: Frag)(using DbCon): List[(State, RowCount)] =
    sql"SELECT $stateCol, count(*)::int $from GROUP BY $stateCol"
      .query[(State, RowCount)]
      .run()
      .toList
      .sortBy((s, n) => (-n.value, s.value))

  @tolerated(LintRule.G45Boundary, "pending G45 (boundaries lift type classes instead of hand .value)")
  def pageOn[R, C, K](
      select: Frag,
      where: Frag,
      table: Table,
      limit: PageSize,
      before: Option[C],
      upTo: Option[C],
      id: R => K
  )(using DbCodec[R], DbCodec[C], DbCodec[K], DbCon): (Vector[R], Boolean) =
    val bounds = sql"${before.fold(sql"")(olderThan(table, _))}${upTo.fold(sql"")(atOrNewer(table, _))}"
    val rows =
      sql"$select$where$bounds${orderBy(table.prefix)} LIMIT ${math.min(limit.value, Int.MaxValue - 1) + 1}"
        .query[R]
        .run()
    val (shown, more) = Paging.cut(rows, Paging.Limit(limit.value))
    if more || upTo.isEmpty then (shown, more)
    else
      val older = shown.lastOption.exists { last =>
        sql"SELECT 1 FROM ${table.name} ${table.alias}$where${olderThan(table, id(last))} LIMIT 1"
          .query[Int]
          .run()
          .nonEmpty
      }
      (shown, older)
