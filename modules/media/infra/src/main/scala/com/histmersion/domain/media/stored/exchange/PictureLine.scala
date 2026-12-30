package com.histmersion
package domain.media.stored.exchange

import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import domain.kernel.rights.{Attribution, Licence}
import domain.media.MediaExchange
import domain.media.assets.{Asset, Bytes, Mime, Name, NewFigure, Rights}
import kernel.boundary.geometry.Ewkb
import kernel.boundary.json.NewtypeJson.given
import util.data.exchange.{Bundle, Entry}
import util.database.stored.StoredCreator
import util.identity.{Origin, Record}
import util.nonempty.NonEmptyVector

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import io.scalaland.chimney.dsl.*

final case class PictureLine(
    uid: Id[Record],
    origin: Id[Origin],
    provider: Asset.Provider,
    providerKey: Asset.Key,
    sourceUrl: Option[Asset.Url],
    originalUrl: Option[Asset.Url],
    name: Name,
    mime: Mime,
    sha256: Bundle.Digest,
    width: Option[NewFigure.Width],
    height: Option[NewFigure.Height],
    kind: Option[AssetLine.Kind],
    caption: Option[Asset.Caption],
    license: Option[Licence.Statement],
    licenseUrl: Option[Licence.Url],
    author: Option[Attribution.Author],
    credit: Option[Attribution.Credit],
    geom: Option[Ewkb.Hex],
    period: Option[AssetLine.Range],
    retrievedAt: Option[Asset.Retrieved],
    updatedAt: Bundle.Time,
    createdAt: Option[Asset.Time],
    creator: StoredCreator
) derives KindlingsJsonValueCodec:
  def asset(content: Bytes, line: Bundle.File.Lines): Either[Problems, Asset] =
    val invalid = NonEmptyVector.one(Bundle.Refused.InvalidRecord(PictureLine.entry, line))
    for
      by <- creator.creator.toRight(invalid)
      known <- kind.fold[Either[Problems, Option[Asset.Kind]]](Right(None))(_.model.map(Some(_)).toRight(invalid))
      geometry <- geom.fold[Either[Problems, Option[Asset.Geometry]]](Right(None))(value =>
        AssetLine.Geometry.geometry(value).map(Some(_))
      )
      range <- period.fold[Either[Problems, Asset.Period]](Right(Asset.Period.open))(value =>
        Asset.Period.stated(start = value.start, end = value.end).left.map(_ => invalid)
      )
    yield
      val at = Asset.Time.lift.carried(updatedAt)
      Asset(
        Id.lift[Asset].carried(uid),
        Asset.revision(at),
        Asset.Origin.Provider(provider, providerKey, page = sourceUrl, original = originalUrl),
        NewFigure(name, mime, content, width, height),
        known,
        caption,
        Rights(statement = license, url = licenseUrl, author = author, credit = credit),
        range,
        geometry,
        None,
        retrievedAt,
        Asset.Provenance(by, created = createdAt, updated = at, origin)
      )

object PictureLine:
  def entry: Entry.Name = Entry.Name("entities/pictures.ndjson")

  def of(value: MediaExchange.Picture): Either[Problems, PictureLine] =
    value.geometry.fold[Either[Problems, Option[Ewkb.Hex]]](Right(None))(AssetLine.Geometry.of(_).map(Some(_))).map {
      geom =>
        value
          .into[PictureLine]
          .withFieldConst(_.uid, value.mark.uid)
          .withFieldConst(_.origin, value.mark.origin)
          .withFieldRenamed(_.key, _.providerKey)
          .withFieldRenamed(_.page, _.sourceUrl)
          .withFieldRenamed(_.original, _.originalUrl)
          .withFieldComputed(_.kind, _.kind.map(AssetLine.Kind.of))
          .withFieldComputed(_.license, _.rights.statement)
          .withFieldComputed(_.licenseUrl, _.rights.url)
          .withFieldComputed(_.author, _.rights.author)
          .withFieldComputed(_.credit, _.rights.credit)
          .withFieldConst(_.geom, geom)
          .withFieldComputed(
            _.period,
            value =>
              value.period.definition match
                case Asset.Period.Definition.Unspecified => None
                case Asset.Period.Definition.Stated      => Some(value.period.into[AssetLine.Range].transform)
          )
          .withFieldRenamed(_.retrieved, _.retrievedAt)
          .withFieldRenamed(_.created, _.createdAt)
          .withFieldConst(_.updatedAt, value.mark.updated)
          .withFieldConst(_.creator, StoredCreator.of(value.mark.creator))
          .transform
    }
