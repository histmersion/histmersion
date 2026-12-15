package com.histmersion
package domain.catalogue.stored.exchange

import domain.catalogue.places.{Place, PlaceExchange}
import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import kernel.boundary.json.NewtypeJson.given
import util.data.exchange.{Bundle, Carried, Kind}
import util.database.stored.StoredCreator
import util.identity.{Origin, Record}
import util.nonempty.NonEmptyVector

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import io.scalaland.chimney.dsl.*

final case class PlaceLine(
    uid: Id[Record],
    origin: Id[Origin],
    id: Place.Id,
    label: Place.Label,
    kind: Place.Kind,
    geom: Option[GeometryHex],
    period: Option[PeriodLine.Range],
    source: Option[Place.Source],
    properties: Option[Json],
    names: Vector[PlaceLine.Name],
    relations: Vector[PlaceLine.Relation],
    links: Vector[PlaceLine.Link],
    types: Vector[PlaceLine.Type],
    updatedAt: Bundle.Time,
    rev: Option[Bundle.Digest],
    creator: Option[StoredCreator]
) derives KindlingsJsonValueCodec:
  def model(line: Bundle.File.Lines): Either[Problems, PlaceExchange.Recorded] =
    for
      geometry <- geom.fold[Either[Problems, Option[Place.Geometry]]](Right(None))(value =>
        GeometryHex.geometry(value).map(Some(_))
      )
      by <- creator.fold[Option[Creator]](Some(Creator.unrecorded))(_.creator).toRight(PlaceLine.invalid(line))
    yield
      val place = this
        .into[Place]
        .withFieldConst(_.geometry, geometry)
        .withFieldConst(_.period, Place.Period(start = period.flatMap(_.start), end = period.flatMap(_.end)))
        .withFieldComputed(
          _.properties,
          value => value.properties.map(json => Place.Properties.lifted(writeToString(json)))
        )
        .withFieldConst(_.dataset, Some(Place.Dataset("local")))
        .enableDefaultValues
        .transform
      PlaceExchange.Recorded(
        place,
        period.map(_.into[Place.Period].transform),
        names.map(
          _.into[Place.Name]
            .withFieldConst(_.placeId, id)
            .withFieldComputed(
              _.period,
              value => Place.Period(start = value.period.flatMap(_.start), end = value.period.flatMap(_.end))
            )
            .withFieldConst(_.manual, Place.Name.Manual(literal = false))
            .withFieldConst(_.importSource, Place.Name.ImportSource(""))
            .withFieldConst(_.importRef, Place.Name.ImportRef(""))
            .withFieldConst(_.importVersion, None)
            .withFieldConst(_.citation, None)
            .transform
        ),
        relations.map(
          _.into[Place.Relation]
            .withFieldConst(_.childId, id)
            .withFieldComputed(
              _.period,
              value => Place.Period(start = value.period.flatMap(_.start), end = value.period.flatMap(_.end))
            )
            .transform
        ),
        links.map(
          _.into[Place.Link]
            .withFieldConst(_.placeId, id)
            .withFieldConst(_.importSource, Place.Link.ImportSource(""))
            .withFieldConst(_.importRef, Place.Link.ImportRef(""))
            .withFieldConst(_.importVersion, None)
            .transform
        ),
        types.map(
          _.into[Place.Type]
            .withFieldConst(_.placeId, id)
            .withFieldComputed(
              _.period,
              value => Place.Period(start = value.period.flatMap(_.start), end = value.period.flatMap(_.end))
            )
            .transform
        ),
        Carried.Mark(uid, origin, updatedAt, by)
      )

object PlaceLine:
  final case class Name(name: Place.Name.Value, lang: Option[Place.Name.Lang], period: Option[PeriodLine.Range])
      derives KindlingsJsonValueCodec
  final case class Relation(parentId: Place.Id, kind: Place.Relation.Kind, period: Option[PeriodLine.Range])
      derives KindlingsJsonValueCodec
  final case class Link(scheme: Place.Link.Scheme, externalId: Place.Link.ExternalId, relation: Place.Link.Relation)
      derives KindlingsJsonValueCodec
  final case class Type(
      typeLabel: Place.Type.TypeLabel,
      period: Option[PeriodLine.Range],
      citekey: Option[Place.Footprint.Citekey]
  ) derives KindlingsJsonValueCodec

  private def invalid(line: Bundle.File.Lines): Problems =
    NonEmptyVector.one(Bundle.Refused.InvalidRecord(Kind.Place.entry, line))

  def of(record: PlaceExchange.Recorded): Either[Problems, PlaceLine] =
    record.place.geometry
      .fold[Either[Problems, Option[GeometryHex]]](Right(None))(value => GeometryHex.of(value).map(Some(_)))
      .map { geom =>
        record.place
          .into[PlaceLine]
          .withFieldConst(_.uid, record.mark.uid)
          .withFieldConst(_.origin, record.mark.origin)
          .withFieldConst(_.geom, geom)
          .withFieldConst(_.period, record.period.map(_.into[PeriodLine.Range].transform))
          .withFieldComputed(
            _.properties,
            value => value.properties.map(json => readFromString[Json](Place.Properties.rawOf(json)))
          )
          .withFieldConst(
            _.names,
            record.names
              .map(
                _.into[Name]
                  .withFieldComputed(_.period, value => Some(value.period.into[PeriodLine.Range].transform))
                  .transform
              )
              .sortBy(value => (value.name, value.lang))(using
                Ordering.Tuple2(using
                  Ordering.by[Place.Name.Value, Bundle.Cursor](Bundle.Cursor.lift.carried(_))(using
                    Bundle.Cursor.codepoint
                  ),
                  Ordering.Option(using
                    Ordering.by[Place.Name.Lang, Bundle.Cursor](Bundle.Cursor.lift.carried(_))(using
                      Bundle.Cursor.codepoint
                    )
                  )
                )
              )
          )
          .withFieldConst(
            _.relations,
            record.relations
              .map(
                _.into[Relation]
                  .withFieldComputed(_.period, value => Some(value.period.into[PeriodLine.Range].transform))
                  .transform
              )
              .sortBy(value => (Bundle.Cursor.lift.carried(value.parentId), Bundle.Cursor.lift.carried(value.kind)))(
                using Ordering.Tuple2(using Bundle.Cursor.codepoint, Bundle.Cursor.codepoint)
              )
          )
          .withFieldConst(
            _.links,
            record.links
              .map(_.into[Link].transform)
              .sortBy(value =>
                (
                  Bundle.Cursor.lift.carried(value.scheme),
                  Bundle.Cursor.lift.carried(value.externalId),
                  Bundle.Cursor.lift.carried(value.relation)
                )
              )(using Ordering.Tuple3(using Bundle.Cursor.codepoint, Bundle.Cursor.codepoint, Bundle.Cursor.codepoint))
          )
          .withFieldConst(
            _.types,
            record.types
              .map(
                _.into[Type]
                  .withFieldComputed(_.period, value => Some(value.period.into[PeriodLine.Range].transform))
                  .transform
              )
              .sortBy(value => Bundle.Cursor.lift.carried(value.typeLabel))(using Bundle.Cursor.codepoint)
          )
          .withFieldConst(_.updatedAt, record.mark.updated)
          .withFieldConst(_.rev, None)
          .withFieldConst(_.creator, Some(StoredCreator.of(record.mark.creator)))
          .transform
      }
