package com.histmersion
package domain.personal

import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.problem.Problems
import domain.personal.PersonalExchange.Kept
import domain.personal.stored.{BookmarkRow, Malformed, NoteRow, ReadMarkRow, StoredOwner, StoredTarget, TargetColumns}
import kernel.boundary.db.NewtypeDb.given
import util.data.exchange.Bundle
import util.database.Schema
import util.database.Sql.{rows, written}
import util.database.stored.StoredCreator

import com.augustnagro.magnum.sql

final class PostgresPersonalExchange extends PersonalExchange.Repository:
  def notes(scope: Bundle.Scope)(using ReadTx): Either[Problems, Vector[Kept[Note]]] =
    val since = PersonalExchange.since(scope)
    sql"""${NoteRow.selected} WHERE ($since::timestamptz IS NULL OR updated_at > $since) ORDER BY id"""
      .query[NoteRow]
      .rows
      .flatMap(found => Malformed.decoded(Schema.Table("notes"), found.map(row => row.note.map(Kept(_, row.removed)))))

  def bookmarks(scope: Bundle.Scope)(using ReadTx): Either[Problems, Vector[Kept[Bookmark]]] =
    val since = PersonalExchange.since(scope)
    sql"""${BookmarkRow.selected} WHERE ($since::timestamptz IS NULL OR updated_at > $since) ORDER BY id"""
      .query[BookmarkRow]
      .rows
      .flatMap(found =>
        Malformed.decoded(Schema.Table("bookmarks"), found.map(row => row.bookmark.map(Kept(_, row.removed))))
      )

  def marks(scope: Bundle.Scope)(using ReadTx): Either[Problems, Vector[ReadMark]] =
    val since = PersonalExchange.since(scope)
    sql"""${ReadMarkRow.selected} WHERE ($since::timestamptz IS NULL OR updated_at > $since) ORDER BY id"""
      .query[ReadMarkRow]
      .rows
      .flatMap(found => Malformed.decoded(Schema.Table("read_marks"), found.map(_.readMark)))

  def note(value: Kept[Note])(using WriteTx): Either[Problems, Unit] =
    val note = value.value
    val columns = TargetColumns.of(note.target)
    val _ =
      sql"""INSERT INTO notes (id, user_id, target_kind, target_id, target_uid, target_label, lat, lon, period_start,
                               period_end, body, origin, created_at, updated_at, deleted_at, creator)
            VALUES (${note.id}, ${StoredOwner.value(note.owner)}, ${columns.kind}, ${columns.key}, ${columns.uid},
                    ${note.shown}, ${columns.latitude}, ${columns.longitude}, ${columns.start}, ${columns.end},
                    ${note.body}, ${note.origin}, ${note.created}, ${note.updated}, ${value.removed},
                    ${StoredCreator.column(note.creator)})
            ON CONFLICT (id) DO UPDATE SET user_id = EXCLUDED.user_id, target_kind = EXCLUDED.target_kind,
              target_id = EXCLUDED.target_id, target_uid = EXCLUDED.target_uid,
              target_label = EXCLUDED.target_label, lat = EXCLUDED.lat, lon = EXCLUDED.lon,
              period_start = EXCLUDED.period_start, period_end = EXCLUDED.period_end, body = EXCLUDED.body,
              origin = EXCLUDED.origin, created_at = EXCLUDED.created_at, updated_at = EXCLUDED.updated_at,
              deleted_at = EXCLUDED.deleted_at, creator = EXCLUDED.creator""".update.written
    Right(())

  def bookmark(value: Kept[Bookmark])(using WriteTx): Either[Problems, Unit] =
    val bookmark = value.value
    val columns = TargetColumns.of(bookmark.target)
    val _ =
      sql"""INSERT INTO bookmarks (id, user_id, target_kind, target_id, target_uid, target_label, lat, lon, zoom,
                                   period_start, period_end, view, label, origin, created_at, updated_at, deleted_at,
                                   creator)
            VALUES (${bookmark.id}, ${StoredOwner.value(bookmark.owner)}, ${columns.kind}, ${columns.key},
                    ${columns.uid}, ${bookmark.shown}, ${columns.latitude}, ${columns.longitude}, ${columns.zoom},
                    ${columns.start}, ${columns.end}, ${columns.state}, ${bookmark.label}, ${bookmark.origin},
                    ${bookmark.created}, ${bookmark.updated}, ${value.removed},
                    ${StoredCreator.column(bookmark.creator)})
            ON CONFLICT (id) DO UPDATE SET user_id = EXCLUDED.user_id, target_kind = EXCLUDED.target_kind,
              target_id = EXCLUDED.target_id, target_uid = EXCLUDED.target_uid,
              target_label = EXCLUDED.target_label, lat = EXCLUDED.lat, lon = EXCLUDED.lon, zoom = EXCLUDED.zoom,
              period_start = EXCLUDED.period_start, period_end = EXCLUDED.period_end, view = EXCLUDED.view,
              label = EXCLUDED.label, origin = EXCLUDED.origin, created_at = EXCLUDED.created_at,
              updated_at = EXCLUDED.updated_at, deleted_at = EXCLUDED.deleted_at,
              creator = EXCLUDED.creator""".update.written
    Right(())

  def mark(value: ReadMark)(using WriteTx): Either[Problems, Unit] =
    val _ =
      sql"""INSERT INTO read_marks (id, user_id, target_kind, target_id, target_uid, target_label, read_at, opened_at,
                                    origin, created_at, updated_at)
            VALUES (${value.id}, ${StoredOwner.value(value.owner)}, ${StoredTarget.item(value.item.kind).wire},
                    ${value.item.key}, ${value.item.uid}, ${value.shown}, ${value.read}, ${value.opened},
                    ${value.origin}, ${value.created}, ${value.updated})
            ON CONFLICT (user_id, target_kind, target_id) DO UPDATE SET target_uid = EXCLUDED.target_uid,
              target_label = EXCLUDED.target_label, read_at = EXCLUDED.read_at, opened_at = EXCLUDED.opened_at,
              origin = EXCLUDED.origin, created_at = EXCLUDED.created_at,
              updated_at = EXCLUDED.updated_at""".update.written
    Right(())
