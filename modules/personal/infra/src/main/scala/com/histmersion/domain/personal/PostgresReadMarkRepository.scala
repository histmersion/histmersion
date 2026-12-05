package com.histmersion.domain.personal

import com.augustnagro.magnum.sql
import com.histmersion.domain.kernel.database.{ReadTx, WriteTx}
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.domain.personal.stored.{Malformed, ReadMarkRow, StoredOwner, StoredTarget}
import com.histmersion.kernel.boundary.db.NewtypeDb.given
import com.histmersion.util.database.{DatabaseProblem, Schema}
import com.histmersion.util.database.Sql.rows
import com.histmersion.util.nonempty.NonEmptyVector

final class PostgresReadMarkRepository extends ReadMark.Repository:
  def marks(owner: Personal.Owner)(using ReadTx): Either[Problems, Vector[ReadMark]] =
    sql"${ReadMarkRow.selected} WHERE ${StoredOwner.is(owner)} ORDER BY updated_at DESC, id DESC"
      .query[ReadMarkRow]
      .rows
      .flatMap(decoded)

  def find(owner: Personal.Owner, item: Target.Item)(using ReadTx): Either[Problems, Option[ReadMark]] =
    val mine = StoredOwner.is(owner)
    sql"""${ReadMarkRow.selected}
           WHERE $mine AND target_kind = ${StoredTarget.item(item.kind).wire} AND target_id = ${item.key}"""
      .query[ReadMarkRow]
      .rows
      .flatMap(decoded)
      .map(_.headOption)

  def write(mark: ReadMark)(using WriteTx): Either[Problems, ReadMark] =
    val owner = StoredOwner.value(mark.owner)
    sql"""INSERT INTO read_marks (id, user_id, target_kind, target_id, target_uid, target_label, read_at, opened_at,
                                  origin, created_at, updated_at)
          VALUES (${mark.id}, $owner, ${StoredTarget.item(mark.item.kind).wire}, ${mark.item.key},
                  ${mark.item.uid}, ${mark.shown}, ${mark.read}, ${mark.opened}, ${mark.origin}, ${mark.created},
                  ${mark.updated})
          ON CONFLICT (user_id, target_kind, target_id) DO UPDATE
             SET target_uid = EXCLUDED.target_uid, target_label = EXCLUDED.target_label, read_at = EXCLUDED.read_at,
                 opened_at = EXCLUDED.opened_at, updated_at = EXCLUDED.updated_at
          RETURNING ${ReadMarkRow.columns}"""
      .query[ReadMarkRow]
      .rows
      .flatMap(decoded)
      .flatMap(
        _.headOption.toRight(
          NonEmptyVector.one(DatabaseProblem.Unreadable(table = readMarks, column = Schema.Column("id")))
        )
      )

  private def readMarks: Schema.Table = Schema.Table("read_marks")

  private def decoded(found: Vector[ReadMarkRow]): Either[Problems, Vector[ReadMark]] =
    Malformed.decoded(readMarks, found.map(_.readMark))
