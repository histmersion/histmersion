package com.histmersion
package domain.media.assets.stored

import domain.catalogue.places.Place
import domain.kernel.entity.{Id, Revision}
import domain.kernel.problem.{Problem, Problems}
import domain.kernel.rights.Licence
import domain.media.assets.{Asset, Bytes, Mime, Name, NewFigure}
import kernel.boundary.db.PeriodDb
import util.database.{DatabaseProblem, Schema}
import util.database.stored.StoredCreator
import util.nonempty.NonEmptyVector

import com.augustnagro.magnum.{sql, Frag}

final private[assets] case class SourceRow(columns: SourceRow.Columns):
  def description: Either[Schema.Column, Asset.Description] =
    for
      kind <- columns._3._1.fold[Either[Schema.Column, Option[Asset.Kind]]](Right(None))(word =>
        Asset.Kind.values.find(kind => AssetRow.word(kind) == word).map(Some(_)).toRight(Schema.Column("kind"))
      )
      period <- columns._3._4.fold[Either[Schema.Column, Asset.Period]](Right(Asset.Period.open))(text =>
        PeriodDb
          .bounds(text)
          .flatMap((start, end) => Asset.Period.stated(start = start, end = end).toOption)
          .toRight(Schema.Column("period"))
      )
      point <- (columns._4._1, columns._4._2) match
        case (Some(lat), Some(lon)) => Right(Some(Place.Point(lat = lat, lon = lon)))
        case (None, None)           => Right(None)
        case _                      => Left(Schema.Column("geom"))
      creator <- StoredCreator.read(columns._4._3).toRight(Schema.Column("creator"))
    yield Asset.Description(
      uid = columns._1._1,
      revision = columns._1._2,
      name = columns._1._3,
      mime = columns._1._4,
      size = columns._2._1,
      sha256 = columns._2._2,
      width = columns._2._3,
      height = columns._2._4,
      kind = kind,
      caption = columns._3._2,
      statement = columns._3._3,
      period = period,
      point = point,
      creator = creator,
      created = columns._4._4
    )

private[assets] object SourceRow:
  type Columns = (
      (Id[Asset], Revision[Asset], Name, Mime),
      (Bytes.Size, Bytes.Digest, Option[NewFigure.Width], Option[NewFigure.Height]),
      (Option[String], Option[Asset.Caption], Option[Licence.Statement], Option[String]),
      (Option[Place.Lat], Option[Place.Lon], String, Option[Asset.Time])
  )

  def selected: Frag = sql"""SELECT uid, (extract(epoch FROM updated_at) * 1000000)::bigint,
    name, mime, length(bytes)::bigint, sha256, width, height, kind, caption, license, period::text,
    ST_Y(ST_PointOnSurface(geom)), ST_X(ST_PointOnSurface(geom)), creator::text, created_at FROM assets"""

  def decoded(rows: Vector[Columns]): Either[Problems, Vector[Asset.Description]] =
    val read = rows.map(row => SourceRow(row).description)
    val problems: Vector[Problem] = read.collect { case Left(column) =>
      DatabaseProblem.Unreadable(table = Schema.Table("assets"), column = column)
    }
    NonEmptyVector.from(problems).toLeft(read.collect { case Right(description) => description })
