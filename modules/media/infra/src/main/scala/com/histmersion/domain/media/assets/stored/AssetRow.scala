package com.histmersion
package domain.media.assets.stored

import domain.catalogue.places.Place
import domain.kernel.entity.{Id, Revision}
import domain.kernel.problem.{Problem, Problems}
import domain.kernel.rights.{Attribution, Licence}
import domain.media.assets.{Asset, Bytes, Mime, Name, NewFigure, Rights}
import kernel.boundary.db.Binary
import kernel.boundary.db.PeriodDb
import util.database.{DatabaseProblem, Schema}
import util.database.stored.StoredCreator
import util.identity.Origin
import util.nonempty.NonEmptyVector

import com.augustnagro.magnum.{sql, Frag}

import java.util.Locale

final private[assets] case class AssetRow(
    uid: Id[Asset],
    revision: Revision[Asset],
    source: Option[Asset.Source],
    provider: Option[Asset.Provider],
    key: Option[Asset.Key],
    page: Option[Asset.Url],
    original: Option[Asset.Url],
    name: Name,
    mime: Mime,
    bytes: Binary,
    sha256: Bytes.Digest,
    width: Option[NewFigure.Width],
    height: Option[NewFigure.Height],
    kind: Option[String],
    caption: Option[Asset.Caption],
    statement: Option[Licence.Statement],
    licenceUrl: Option[Licence.Url],
    author: Option[Attribution.Author],
    credit: Option[Attribution.Credit],
    period: Option[String],
    geometry: Option[Binary],
    thumb: Option[Binary],
    thumbMime: Option[Mime],
    thumbWidth: Option[NewFigure.Width],
    thumbHeight: Option[NewFigure.Height],
    retrieved: Option[Asset.Retrieved],
    creator: String,
    created: Option[Asset.Time],
    updated: Asset.Time,
    origin: Id[Origin],
    latitude: Option[Place.Lat],
    longitude: Option[Place.Lon],
    geometryPoint: Boolean
):
  def asset: Either[Schema.Column, Asset] =
    for
      ownership <- (source, provider, key, page, retrieved) match
        case (Some(source), None, _, _, _) => Right(Asset.Origin.Source(source, page = page, original = original))
        case (None, Some(provider), Some(key), Some(page), Some(_)) =>
          Right(Asset.Origin.Provider(provider = provider, key = key, page = Some(page), original = original))
        case _ => Left(Schema.Column("provider"))
      span <- period.fold[Either[Schema.Column, Asset.Period]](Right(Asset.Period.open))(text =>
        PeriodDb
          .bounds(text)
          .flatMap((start, end) => Asset.Period.stated(start = start, end = end).toOption)
          .toRight(Schema.Column("period"))
      )
      classified <- kind.fold[Either[Schema.Column, Option[Asset.Kind]]](Right(None))(word =>
        Asset.Kind.values.find(k => AssetRow.word(k) == word).map(Some(_)).toRight(Schema.Column("kind"))
      )
      thumbnail <- (thumb, thumbMime) match
        case (None, None)              => Right(None)
        case (Some(bytes), Some(mime)) =>
          Right(
            Some(
              NewFigure(
                name = name,
                mime = mime,
                bytes = Bytes.lift.carried(bytes),
                width = thumbWidth,
                height = thumbHeight
              )
            )
          )
        case _ => Left(Schema.Column("thumb_mime"))
      by <- StoredCreator.read(creator).toRight(Schema.Column("creator"))
      figure = NewFigure(name = name, mime = mime, bytes = Bytes.lift.carried(bytes), width = width, height = height)
      _ <- Either.cond(figure.sha256 == sha256, (), Schema.Column("sha256"))
    yield Asset(
      uid = uid,
      revision = revision,
      origin = ownership,
      figure = figure,
      kind = classified,
      caption = caption,
      rights = Rights(statement = statement, url = licenceUrl, author = author, credit = credit),
      period = span,
      geometry = geometry.map(encoded =>
        Asset.Geometry.stored(
          Asset.Geometry.Wkb.lift.carried(encoded),
          latitude.zip(longitude).map((lat, lon) => Place.Point(lat = lat, lon = lon)),
          if geometryPoint then Asset.Geometry.Form.Point else Asset.Geometry.Form.Shape
        )
      ),
      thumbnail = thumbnail,
      retrieved = retrieved,
      provenance = Asset.Provenance(creator = by, created = created, updated = updated, origin = origin)
    )

private[assets] object AssetRow:
  type Columns = (
      (
          (Id[Asset], Revision[Asset], Option[Asset.Source], Option[Asset.Provider]),
          (Option[Asset.Key], Option[Asset.Url], Option[Asset.Url], Name),
          (Mime, Binary, Bytes.Digest, Option[NewFigure.Width]),
          (Option[NewFigure.Height], Option[String], Option[Asset.Caption], Option[Licence.Statement])
      ),
      (
          (Option[Licence.Url], Option[Attribution.Author], Option[Attribution.Credit], Option[String]),
          (Option[Binary], Option[Binary], Option[Mime], Option[NewFigure.Width]),
          (Option[NewFigure.Height], Option[Asset.Retrieved], String, Option[Asset.Time]),
          (Asset.Time, Id[Origin], Option[Place.Lat], Option[Place.Lon])
      ),
      Boolean
  )

  def fromTuple(tuple: Columns): AssetRow =
    AssetRow(
      uid = tuple._1._1._1,
      revision = tuple._1._1._2,
      source = tuple._1._1._3,
      provider = tuple._1._1._4,
      key = tuple._1._2._1,
      page = tuple._1._2._2,
      original = tuple._1._2._3,
      name = tuple._1._2._4,
      mime = tuple._1._3._1,
      bytes = tuple._1._3._2,
      sha256 = tuple._1._3._3,
      width = tuple._1._3._4,
      height = tuple._1._4._1,
      kind = tuple._1._4._2,
      caption = tuple._1._4._3,
      statement = tuple._1._4._4,
      licenceUrl = tuple._2._1._1,
      author = tuple._2._1._2,
      credit = tuple._2._1._3,
      period = tuple._2._1._4,
      geometry = tuple._2._2._1,
      thumb = tuple._2._2._2,
      thumbMime = tuple._2._2._3,
      thumbWidth = tuple._2._2._4,
      thumbHeight = tuple._2._3._1,
      retrieved = tuple._2._3._2,
      creator = tuple._2._3._3,
      created = tuple._2._3._4,
      updated = tuple._2._4._1,
      origin = tuple._2._4._2,
      latitude = tuple._2._4._3,
      longitude = tuple._2._4._4,
      geometryPoint = tuple._3
    )

  def word(kind: Asset.Kind): String = kind.toString.toLowerCase(Locale.ROOT)

  def range(period: Asset.Period): Option[String] =
    period.definition match
      case Asset.Period.Definition.Unspecified => None
      case Asset.Period.Definition.Stated      => Some(PeriodDb.text(start = period.start, end = period.end))

  def selected: Frag =
    sql"""SELECT uid, (extract(epoch FROM updated_at) * 1000000)::bigint,
                 citekey, provider, provider_key, source_url, original_url, name, mime, bytes, sha256,
                 width, height, kind, caption, license, license_url, author, credit, period::text,
                 ST_AsEWKB(geom), thumb, thumb_mime, thumb_width, thumb_height, retrieved_at,
                 creator::text, created_at, updated_at, origin,
                 ST_Y(ST_PointOnSurface(geom)), ST_X(ST_PointOnSurface(geom)),
                 coalesce(GeometryType(geom) = 'POINT' AND ST_NDims(geom) = 2, false) FROM assets"""

  def decoded(rows: Vector[AssetRow]): Either[Problems, Vector[Asset]] =
    val read = rows.map(_.asset)
    val problems: Vector[Problem] = read.collect { case Left(column) =>
      DatabaseProblem.Unreadable(table = Schema.Table("assets"), column = column)
    }
    NonEmptyVector.from(problems).toLeft(read.collect { case Right(asset) => asset })
