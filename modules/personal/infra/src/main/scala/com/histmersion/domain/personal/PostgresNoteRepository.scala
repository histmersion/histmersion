package com.histmersion.domain.personal

import com.augustnagro.magnum.sql
import com.histmersion.domain.kernel.database.{ReadTx, WriteTx}
import com.histmersion.domain.kernel.entity.Id
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.domain.personal.stored.{Malformed, NoteRow, StoredOwner, TargetColumns}
import com.histmersion.kernel.boundary.db.NewtypeDb.given
import com.histmersion.util.database.Schema
import com.histmersion.util.database.Sql.{rows, written}
import com.histmersion.util.database.stored.StoredCreator
import com.histmersion.util.nonempty.NonEmptyVector

final class PostgresNoteRepository extends Note.Repository:
  def live(owner: Personal.Owner)(using ReadTx): Either[Problems, Vector[Note]] =
    sql"""${NoteRow.selected} WHERE ${StoredOwner.is(owner)} AND deleted_at IS NULL
           ORDER BY updated_at DESC, id DESC"""
      .query[NoteRow]
      .rows
      .flatMap(decoded)

  def find(owner: Personal.Owner, note: Id[Note])(using ReadTx): Either[Problems, Option[Note]] =
    sql"${NoteRow.selected} WHERE id = $note AND ${StoredOwner.is(owner)} AND deleted_at IS NULL"
      .query[NoteRow]
      .rows
      .flatMap(decoded)
      .map(_.headOption)

  def insert(note: Note)(using WriteTx): Either[Problems, Note] =
    val columns = TargetColumns.of(note.target)
    val owner = StoredOwner.value(note.owner)
    missingUnlessOne(
      note,
      sql"""INSERT INTO notes (id, user_id, target_kind, target_id, target_uid, target_label, lat, lon, period_start,
                               period_end, body, origin, created_at, updated_at, creator)
            VALUES (${note.id}, $owner, ${columns.kind}, ${columns.key}, ${columns.uid}, ${note.shown},
                    ${columns.latitude}, ${columns.longitude}, ${columns.start}, ${columns.end}, ${note.body},
                    ${note.origin}, ${note.created}, ${note.updated},
                    ${StoredCreator.written(note.creator)}::jsonb)""".update.written
    )

  def edit(note: Note, read: Personal.Time)(using WriteTx): Either[Problems, Note] =
    val mine = StoredOwner.is(note.owner)
    val count =
      sql"""UPDATE notes SET body = ${note.body}, updated_at = ${note.updated}
             WHERE id = ${note.id} AND $mine AND deleted_at IS NULL AND updated_at = $read""".update.written
    if count == 1 then Right(note) else Left(NonEmptyVector.one(Note.Problem.Changed(note.id, read)))

  def remove(note: Note, at: Personal.Time)(using WriteTx): Either[Problems, Unit] =
    missingUnlessOne(
      note,
      sql"""UPDATE notes SET deleted_at = $at, updated_at = $at
             WHERE id = ${note.id} AND ${StoredOwner.is(note.owner)} AND deleted_at IS NULL""".update.written
    ).map(_ => ())

  private def missingUnlessOne(note: Note, count: Int): Either[Problems, Note] =
    if count == 1 then Right(note) else Left(NonEmptyVector.one(Note.Problem.Missing(note.id)))

  private def decoded(found: Vector[NoteRow]): Either[Problems, Vector[Note]] =
    Malformed.decoded(Schema.Table("notes"), found.map(_.note))
