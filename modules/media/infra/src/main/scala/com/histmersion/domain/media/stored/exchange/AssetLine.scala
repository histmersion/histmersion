package com.histmersion
package domain.media.stored.exchange

import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import domain.kernel.rights.Licence
import domain.kernel.time.Year
import domain.media.MediaExchange
import domain.media.assets.{Asset, Mime, Name, NewFigure}
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import util.data.exchange.{Bundle, Kind as ExchangeKind}
import util.database.stored.StoredCreator
import util.identity.{Origin, Record}
import util.nonempty.NonEmptyVector

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import io.github.iltotore.iron.constraint.any.Pure
import io.scalaland.chimney.dsl.*

import java.util.Locale

final case class AssetLine(
    uid: Id[Record],
    origin: Id[Origin],
    sourceUid: Id[Record],
    name: Name,
    mime: Mime,
    sha256: Bundle.Digest,
    width: Option[NewFigure.Width],
    height: Option[NewFigure.Height],
    kind: Option[AssetLine.Kind],
    caption: Option[Asset.Caption],
    license: Option[Licence.Statement],
    geom: Option[GeometryHex],
    period: Option[AssetLine.Range],
    updatedAt: Bundle.Time,
    rev: Option[Bundle.Digest],
    creator: Option[StoredCreator]
) derives KindlingsJsonValueCodec:
  def checked(line: Bundle.File.Lines): Either[Problems, Unit] =
    val invalid = NonEmptyVector.one(Bundle.Refused.InvalidRecord(ExchangeKind.Asset.entry, line))
    for
      _ <- Either.cond(creator.forall(_.creator.nonEmpty) && kind.forall(_.model.nonEmpty), (), invalid)
      _ <- geom.fold[Either[Problems, Unit]](Right(()))(GeometryHex.geometry(_).map(_ => ()))
      _ <- period.fold[Either[Problems, Unit]](Right(()))(value =>
        Asset.Period.stated(start = value.start, end = value.end).left.map(_ => invalid).map(_ => ())
      )
    yield ()

object AssetLine:
  final case class Range(start: Option[Year], end: Option[Year]) derives KindlingsJsonValueCodec

  type Kind = Kind.T
  object Kind extends Newtype[String, Pure]:
    def of(value: Asset.Kind): Kind = carry(value.toString.toLowerCase(Locale.ROOT))
    extension (value: Kind) def model: Option[Asset.Kind] = Asset.Kind.values.find(of(_) == value)

  def of(value: MediaExchange.Figure, source: Id[Record]): Either[Problems, AssetLine] =
    value.geometry.fold[Either[Problems, Option[GeometryHex]]](Right(None))(GeometryHex.of(_).map(Some(_))).map { geom =>
      value
        .into[AssetLine]
        .withFieldConst(_.uid, value.mark.uid)
        .withFieldConst(_.origin, value.mark.origin)
        .withFieldConst(_.sourceUid, source)
        .withFieldComputed(_.kind, _.kind.map(Kind.of))
        .withFieldConst(_.geom, geom)
        .withFieldComputed(
          _.period,
          value =>
            value.period.definition match
              case Asset.Period.Definition.Unspecified => None
              case Asset.Period.Definition.Stated      => Some(value.period.into[Range].transform)
        )
        .withFieldConst(_.updatedAt, value.mark.updated)
        .withFieldConst(_.rev, None)
        .withFieldConst(_.creator, Some(StoredCreator.of(value.mark.creator)))
        .transform
    }
