package com.histmersion.domain.personal

import com.augustnagro.magnum.sql
import com.histmersion.domain.kernel.database.{ReadTx, WriteTx}
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.kernel.boundary.db.NewtypeDb.given
import com.histmersion.util.database.{DatabaseProblem, Schema}
import com.histmersion.util.database.Sql.rows
import com.histmersion.util.nonempty.NonEmptyVector

final class PostgresSeenRepository extends Seen.Repository:
  def marks()(using ReadTx): Either[Problems, Map[Seen.Board, Personal.Time]] =
    sql"SELECT board, seen_at FROM ui_seen".query[(Seen.Board, Personal.Time)].rows.map(_.toMap)

  def mark(board: Seen.Board, at: Personal.Time)(using WriteTx): Either[Problems, Personal.Time] =
    sql"""INSERT INTO ui_seen (board, seen_at) VALUES ($board, $at)
          ON CONFLICT (board) DO UPDATE SET seen_at = greatest(ui_seen.seen_at, EXCLUDED.seen_at)
          RETURNING seen_at"""
      .query[Personal.Time]
      .rows
      .flatMap(
        _.headOption.toRight(
          NonEmptyVector
            .one(DatabaseProblem.Unreadable(table = Schema.Table("ui_seen"), column = Schema.Column("seen_at")))
        )
      )
