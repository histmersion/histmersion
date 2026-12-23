package com.histmersion
package domain.media.assets

import domain.kernel.database.ReadTx
import domain.kernel.problem.Problems
import domain.media.assets.stored.PictureRow
import kernel.Newtype
import kernel.boundary.db.NewtypeDb.given
import kernel.boundary.db.TextArrayDb.given
import util.database.{DatabaseProblem, Schema}
import util.database.Sql.rows
import util.nonempty.NonEmptyVector

import com.augustnagro.magnum.sql
import io.github.iltotore.iron.constraint.any.Pure

final private[histmersion] class CardRepo extends CardService.Repository:
  def cards(query: CardPicture.Query)(using ReadTx): Either[Problems, Vector[CardPicture]] =
    val roles = CardRepo.Role.ordered
    val alternatives = query.alternatives
    val items = query.items
    val rows = sql"""WITH chosen AS (
      SELECT DISTINCT ON (a.uid) a.uid, m.role, m.rank, (m.target_id = ${query.target.key}) AS own,
        array_position($roles::text[], m.role) AS position
      FROM media_links m JOIN assets a ON a.uid = m.asset_uid
      WHERE m.target_type = ${query.target.word}
        AND (a.thumb IS NOT NULL OR m.target_type = 'source')
        AND (m.target_id = ${query.target.key} OR m.target_id = ANY($alternatives::text[]) OR m.item = ANY($items::text[]))
      ORDER BY a.uid, (m.target_id = ${query.target.key}) DESC, array_position($roles::text[], m.role),
        m.rank, m.target_id COLLATE "C", m.role COLLATE "C")
      SELECT ${PictureRow.selected(
        PictureRow.Dimensions.Thumbnail
      )}, c.role FROM chosen c JOIN assets a ON a.uid = c.uid
      ORDER BY c.position, c.own DESC, c.rank, a.uid LIMIT ${query.limit}"""
      .query[(PictureRow.Columns, String)]
      .rows
    rows.flatMap { found =>
      val read = found.map { (columns, role) =>
        for
          picture <- PictureRow(columns)
            .picture(Vector.empty)
            .left
            .map(column => NonEmptyVector.one(DatabaseProblem.Unreadable(Schema.Table("assets"), column)))
          classified <- MediaRole.values
            .find(_.word == role)
            .toRight(NonEmptyVector.one(DatabaseProblem.Unreadable(Schema.Table("media_links"), Schema.Column("role"))))
        yield CardPicture(picture, classified)
      }
      NonEmptyVector
        .from(read.collect { case Left(problems) => problems.toVector }.flatten)
        .toLeft(read.collect { case Right(picture) => picture })
    }

private[histmersion] object CardRepo:
  type Role = Role.T
  object Role extends Newtype[String, Pure]:
    def ordered: Vector[Role] = MediaRole.values.toVector.map(role => carry(role.word))
