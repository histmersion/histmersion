package com.histmersion
package domain.media.assets.stored

import domain.kernel.entity.{Id, Revision}
import domain.kernel.problem.{Problem, Problems}
import domain.kernel.rights.{Attribution, Licence}
import domain.media.assets.{Asset, Bytes, DisplayedPicture, MediaItem, Mime, Name, NewFigure, Rights}
import util.database.{DatabaseProblem, Schema}
import util.nonempty.NonEmptyVector

import com.augustnagro.magnum.{sql, Frag}

final private[assets] case class PictureRow(columns: PictureRow.Columns):
  def picture(targets: Vector[DisplayedPicture]): Either[Schema.Column, MediaItem] =
    val uid = columns._1._1._1
    val source = columns._1._1._3
    val provider = columns._1._1._4
    val key = columns._1._2._1
    val page = columns._1._2._2
    val original = columns._1._2._3
    val retrieved = columns._2._3
    for
      origin <- (source, provider, key, page, retrieved) match
        case (Some(source), None, _, _, _) => Right(Asset.Origin.Source(source, page = page, original = original))
        case (None, Some(provider), Some(key), Some(page), Some(_)) =>
          Right(Asset.Origin.Provider(provider = provider, key = key, page = Some(page), original = original))
        case _ => Left(Schema.Column("provider"))
      kind <- columns._1._4._1.fold[Either[Schema.Column, Option[Asset.Kind]]](Right(None))(word =>
        Asset.Kind.values.find(kind => AssetRow.word(kind) == word).map(Some(_)).toRight(Schema.Column("kind"))
      )
    yield MediaItem(
      uid = uid,
      revision = columns._1._1._2,
      origin = origin,
      name = columns._1._2._4,
      mime = columns._1._3._1,
      size = columns._1._3._2,
      width = columns._1._3._3,
      height = columns._1._3._4,
      kind = kind,
      caption = columns._1._4._2,
      rights =
        Rights(statement = columns._1._4._3, url = columns._1._4._4, author = columns._2._1, credit = columns._2._2),
      retrieved = retrieved,
      thumbnail = if columns._2._4 then MediaItem.Thumbnail.Stored else MediaItem.Thumbnail.Absent,
      targets = targets.filter(_.asset == uid)
    )

private[assets] object PictureRow:
  type Columns = (
      (
          (Id[Asset], Revision[Asset], Option[Asset.Source], Option[Asset.Provider]),
          (Option[Asset.Key], Option[Asset.Url], Option[Asset.Url], Name),
          (Mime, Bytes.Size, Option[NewFigure.Width], Option[NewFigure.Height]),
          (Option[String], Option[Asset.Caption], Option[Licence.Statement], Option[Licence.Url])
      ),
      (Option[Attribution.Author], Option[Attribution.Credit], Option[Asset.Retrieved], Boolean)
  )

  enum Dimensions:
    case Original, Thumbnail

  def selected: Frag = selected(Dimensions.Original)

  def selected(dimensions: Dimensions): Frag =
    val width = dimensions match
      case Dimensions.Original  => sql"a.width"
      case Dimensions.Thumbnail => sql"coalesce(a.thumb_width, a.width)"
    val height = dimensions match
      case Dimensions.Original  => sql"a.height"
      case Dimensions.Thumbnail => sql"coalesce(a.thumb_height, a.height)"
    sql"""a.uid, (extract(epoch FROM a.updated_at) * 1000000)::bigint,
    a.citekey, a.provider, a.provider_key, a.source_url, a.original_url, a.name, a.mime,
    length(a.bytes)::bigint, $width, $height, a.kind, a.caption, a.license, a.license_url,
    a.author, a.credit, a.retrieved_at, a.thumb IS NOT NULL"""

  def decoded(rows: Vector[Columns], targets: Vector[DisplayedPicture]): Either[Problems, Vector[MediaItem]] =
    val read = rows.map(row => PictureRow(row).picture(targets))
    val problems: Vector[Problem] = read.collect { case Left(column) =>
      DatabaseProblem.Unreadable(table = Schema.Table("assets"), column = column)
    }
    NonEmptyVector.from(problems).toLeft(read.collect { case Right(picture) => picture })
