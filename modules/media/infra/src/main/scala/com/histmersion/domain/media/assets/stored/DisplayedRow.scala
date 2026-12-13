package com.histmersion
package domain.media.assets.stored

import domain.kernel.entity.Id
import domain.kernel.problem.{Problem, Problems}
import domain.media.assets.{Asset, DisplayedPicture, MediaRole, PictureTarget}
import util.database.{DatabaseProblem, Schema}
import util.nonempty.NonEmptyVector

import com.augustnagro.magnum.{sql, Frag}

final private[assets] case class DisplayedRow(
    asset: Id[Asset],
    targetType: String,
    targetId: PictureTarget.Id,
    role: String,
    property: Option[DisplayedPicture.Property],
    item: Option[DisplayedPicture.Item],
    rank: DisplayedPicture.Rank,
    basis: Option[DisplayedPicture.Basis]
):
  def picture: Either[Schema.Column, DisplayedPicture] =
    for
      target <- PictureTarget.from(targetType, targetId).toRight(Schema.Column("target_type"))
      classified <- MediaRole.values.find(_.word == role).toRight(Schema.Column("role"))
    yield DisplayedPicture(asset, target, classified, property, item, rank, basis)

private[assets] object DisplayedRow:
  type Columns = (
      (Id[Asset], String, PictureTarget.Id, String),
      (
          Option[DisplayedPicture.Property],
          Option[DisplayedPicture.Item],
          DisplayedPicture.Rank,
          Option[DisplayedPicture.Basis]
      )
  )

  def fromTuple(columns: Columns): DisplayedRow = DisplayedRow(
    asset = columns._1._1,
    targetType = columns._1._2,
    targetId = columns._1._3,
    role = columns._1._4,
    property = columns._2._1,
    item = columns._2._2,
    rank = columns._2._3,
    basis = columns._2._4
  )

  def selected: Frag = sql"SELECT asset_uid, target_type, target_id, role, property, item, rank, basis FROM media_links"

  def order: Frag =
    sql"ORDER BY target_type COLLATE \"C\", target_id COLLATE \"C\", rank, role COLLATE \"C\", asset_uid"

  def decoded(rows: Vector[DisplayedRow]): Either[Problems, Vector[DisplayedPicture]] =
    val read = rows.map(_.picture)
    val problems: Vector[Problem] = read.collect { case Left(column) =>
      DatabaseProblem.Unreadable(table = Schema.Table("media_links"), column = column)
    }
    NonEmptyVector.from(problems).toLeft(read.collect { case Right(picture) => picture })
