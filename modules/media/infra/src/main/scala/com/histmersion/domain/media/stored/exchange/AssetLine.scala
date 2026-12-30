package com.histmersion
package domain.media.stored.exchange

import domain.catalogue.places.Place
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import domain.kernel.rights.{Attribution, Licence}
import domain.kernel.time.Year
import domain.media.MediaExchange
import domain.media.assets.{Asset, Mime, Name, NewFigure}
import kernel.Newtype
import kernel.boundary.geometry.Ewkb
import kernel.boundary.json.NewtypeJson.given
import util.data.exchange.{Bundle, Kind as ExchangeKind}
import util.database.stored.StoredCreator
import util.identity.{Origin, Record}
import util.nonempty.NonEmptyVector

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import io.github.iltotore.iron.constraint.any.Pure
import io.scalaland.chimney.dsl.*

import java.util.{HexFormat, Locale}

import scala.collection.immutable.ArraySeq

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
    geom: Option[Ewkb.Hex],
    period: Option[AssetLine.Range],
    updatedAt: Bundle.Time,
    rev: Option[Bundle.Digest],
    creator: Option[StoredCreator],
    sourceUrl: Option[Asset.Url],
    originalUrl: Option[Asset.Url],
    licenseUrl: Option[Licence.Url],
    author: Option[Attribution.Author],
    credit: Option[Attribution.Credit],
    retrievedAt: Option[Asset.Retrieved]
) derives KindlingsJsonValueCodec:
  def checked(line: Bundle.File.Lines): Either[Problems, Unit] =
    val invalid = NonEmptyVector.one(Bundle.Refused.InvalidRecord(ExchangeKind.Asset.entry, line))
    for
      _ <- Either.cond(creator.forall(_.creator.nonEmpty) && kind.forall(_.model.nonEmpty), (), invalid)
      _ <- geom.fold[Either[Problems, Unit]](Right(()))(AssetLine.Geometry.geometry(_).map(_ => ()))
      _ <- period.fold[Either[Problems, Unit]](Right(()))(value =>
        Asset.Period.stated(start = value.start, end = value.end).left.map(_ => invalid).map(_ => ())
      )
    yield ()

object AssetLine:
  object Geometry:
    private def invalid: Problems =
      NonEmptyVector.one(Bundle.Refused.InvalidRecord(ExchangeKind.Asset.entry, Bundle.File.Lines(1)))

    def of(geometry: Asset.Geometry): Either[Problems, Ewkb.Hex] = geometry.fold(
      point = point =>
        Ewkb
          .write(
            Ewkb.Geometry.Point(
              Ewkb.Position(
                x = Ewkb.Coordinate.lift.carried(point.lon),
                y = Ewkb.Coordinate.lift.carried(point.lat)
              )
            )
          )
          .toRight(invalid),
      shape = shape => Ewkb.read(Raw.hex(shape)).flatMap(Ewkb.write).toRight(invalid)
    )

    def geometry(value: Ewkb.Hex): Either[Problems, Asset.Geometry] =
      Ewkb
        .read(value)
        .map {
          case Ewkb.Geometry.Point(point) =>
            Asset.Geometry.point(
              Place.Point(
                lat = Place.Lat.lift.carried(point.y),
                lon = Place.Lon.lift.carried(point.x)
              )
            )
          case Ewkb.Geometry.LineString(_) | Ewkb.Geometry.Polygon(_) | Ewkb.Geometry.MultiPoint(_) |
              Ewkb.Geometry.MultiLineString(_) | Ewkb.Geometry.MultiPolygon(_) | Ewkb.Geometry.Collection(_) =>
            Asset.Geometry.stored(Raw.wkb(value), None, Asset.Geometry.Form.Shape)
        }
        .toRight(invalid)

    private object Raw extends Newtype[ArraySeq[Byte], Pure]:
      def hex(value: Asset.Geometry.Wkb): Ewkb.Hex =
        Ewkb.Hex.lift.carried(Text.of(unwrap(lift.carried(value)).map(HexFormat.of().toHexDigits(_)).mkString))
      def wkb(value: Ewkb.Hex): Asset.Geometry.Wkb =
        Asset.Geometry.Wkb.lift.carried(carry(ArraySeq.from(HexFormat.of().parseHex(Ewkb.Hex.text(value)))))

    private object Text extends Newtype[String, Pure]:
      def of(value: String): T = carry(value)

  final case class Range(start: Option[Year], end: Option[Year]) derives KindlingsJsonValueCodec

  type Kind = Kind.T
  object Kind extends Newtype[String, Pure]:
    def of(value: Asset.Kind): Kind = carry(value.toString.toLowerCase(Locale.ROOT))
    extension (value: Kind) def model: Option[Asset.Kind] = Asset.Kind.values.find(of(_) == value)

  def of(value: MediaExchange.Figure, source: Id[Record]): Either[Problems, AssetLine] =
    value.geometry.fold[Either[Problems, Option[Ewkb.Hex]]](Right(None))(Geometry.of(_).map(Some(_))).map { geom =>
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
        .withFieldRenamed(_.page, _.sourceUrl)
        .withFieldRenamed(_.original, _.originalUrl)
        .withFieldRenamed(_.licenceUrl, _.licenseUrl)
        .withFieldRenamed(_.retrieved, _.retrievedAt)
        .transform
    }
