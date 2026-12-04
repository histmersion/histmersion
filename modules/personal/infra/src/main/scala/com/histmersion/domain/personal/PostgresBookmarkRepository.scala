package com.histmersion.domain.personal

import com.augustnagro.magnum.sql
import com.histmersion.domain.kernel.database.{ReadTx, WriteTx}
import com.histmersion.domain.kernel.entity.Id
import com.histmersion.domain.kernel.problem.{Problem, Problems}
import com.histmersion.domain.personal.stored.{BookmarkRow, StoredTarget, TargetColumns}
import com.histmersion.kernel.boundary.db.NewtypeDb.given
import com.histmersion.util.database.{DatabaseProblem, Schema}
import com.histmersion.util.database.Sql.{rows, written}
import com.histmersion.util.database.stored.StoredCreator
import com.histmersion.util.nonempty.NonEmptyVector

final class PostgresBookmarkRepository extends Bookmark.Repository:
  def live(owner: Personal.Owner)(using ReadTx): Either[Problems, Vector[Bookmark]] =
    sql"""${BookmarkRow.selected} WHERE user_id = $owner AND deleted_at IS NULL
           ORDER BY created_at DESC, id DESC"""
      .query[BookmarkRow]
      .rows
      .flatMap(decoded)

  def find(owner: Personal.Owner, bookmark: Id[Bookmark])(using ReadTx): Either[Problems, Option[Bookmark]] =
    sql"${BookmarkRow.selected} WHERE id = $bookmark AND user_id = $owner AND deleted_at IS NULL"
      .query[BookmarkRow]
      .rows
      .flatMap(decoded)
      .map(_.headOption)

  def ofItem(owner: Personal.Owner, item: Target.Item)(using ReadTx): Either[Problems, Option[Bookmark]] =
    sql"""${BookmarkRow.selected}
           WHERE user_id = $owner AND target_kind = ${StoredTarget.item(item.kind).wire} AND target_id = ${item.key}
             AND deleted_at IS NULL"""
      .query[BookmarkRow]
      .rows
      .flatMap(decoded)
      .map(_.headOption)

  def insert(bookmark: Bookmark)(using WriteTx): Either[Problems, Bookmark] =
    val columns = TargetColumns.of(bookmark.target)
    counted(
      bookmark,
      sql"""INSERT INTO bookmarks (id, user_id, target_kind, target_id, target_uid, target_label, lat, lon, zoom,
                                   period_start, period_end, view, label, origin, created_at, updated_at, creator)
            VALUES (${bookmark.id}, ${bookmark.owner}, ${columns.kind}, ${columns.key}, ${columns.uid},
                    ${bookmark.shown}, ${columns.latitude}, ${columns.longitude}, ${columns.zoom}, ${columns.start},
                    ${columns.end}, ${columns.state}, ${bookmark.label}, ${bookmark.origin}, ${bookmark.created},
                    ${bookmark.updated}, ${StoredCreator.written(bookmark.creator)}::jsonb)""".update.written
    )

  def relabel(bookmark: Bookmark)(using WriteTx): Either[Problems, Bookmark] =
    counted(
      bookmark,
      sql"""UPDATE bookmarks SET label = ${bookmark.label}, updated_at = ${bookmark.updated}
             WHERE id = ${bookmark.id} AND user_id = ${bookmark.owner} AND deleted_at IS NULL""".update.written
    )

  def remove(bookmark: Bookmark, at: Personal.Time)(using WriteTx): Either[Problems, Unit] =
    counted(
      bookmark,
      sql"""UPDATE bookmarks SET deleted_at = $at, updated_at = $at
             WHERE id = ${bookmark.id} AND user_id = ${bookmark.owner} AND deleted_at IS NULL""".update.written
    ).map(_ => ())

  private def counted(bookmark: Bookmark, count: Int): Either[Problems, Bookmark] =
    if count == 1 then Right(bookmark) else Left(NonEmptyVector.one(Bookmark.Problem.Missing(bookmark.id)))

  private def decoded(found: Vector[BookmarkRow]): Either[Problems, Vector[Bookmark]] =
    val read = found.map(_.bookmark)
    val unreadable: Vector[Problem] = read.collect { case Left(malformed) =>
      DatabaseProblem.Unreadable(table = Schema.Table("bookmarks"), column = malformed.column)
    }
    NonEmptyVector.from(unreadable).toLeft(read.collect { case Right(bookmark) => bookmark })
