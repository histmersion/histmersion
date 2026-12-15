package com.histmersion
package domain.catalogue.stored.exchange

import domain.catalogue.events.{Event, EventExchange, EventPlan, EventPrecision, EventScale}
import domain.catalogue.places.Place
import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import domain.kernel.time.Year
import kernel.boundary.json.NewtypeJson.given
import util.data.exchange.{Bundle, Carried, Kind}
import util.database.stored.StoredCreator
import util.identity.{Origin, Record}
import util.nonempty.NonEmptyVector

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.optics.syntax.*
import io.scalaland.chimney.dsl.*

final case class EventLine(
    uid: Id[Record],
    origin: Id[Origin],
    id: Event.Id,
    label: Event.Label,
    kind: Event.Kind,
    notBefore: Option[Year],
    beginBy: Option[Year],
    endFrom: Option[Year],
    notAfter: Option[Year],
    historicity: Event.Historicity,
    geom: Option[GeometryHex],
    placeId: Option[Place.Id],
    parentUid: Option[Id[Record]],
    description: Option[Event.Description],
    citekey: Option[Event.Citekey],
    sourceUid: Option[Id[Record]],
    datings: Vector[EventLine.Dating],
    edges: Vector[EventLine.Edge],
    participants: Vector[EventLine.Participant],
    updatedAt: Bundle.Time,
    scale: Option[Event.Scale],
    catalogue: Option[Event.Catalogue],
    names: Option[Vector[Event.Names]],
    wikidata: Option[Event.Wikidata],
    central: Option[Event.Central],
    plusMinus: Option[Event.PlusMinus],
    datingMethod: Option[Event.DatingMethod],
    rev: Option[Bundle.Digest],
    creator: Option[StoredCreator]
) derives KindlingsJsonValueCodec:
  def model(ids: Map[Id[Record], Event.Id], line: Bundle.File.Lines): Either[Problems, EventPlan.Snapshot] =
    val span = Event.TimeSpan(notBefore = notBefore, beginBy = beginBy, endFrom = endFrom, notAfter = notAfter)
    for
      geometry <- geom.fold[Either[Problems, Option[Event.Geometry]]](Right(None))(value =>
        GeometryHex.geometry(value).map(value => Some(Event.Geometry.lift.carried(value)))
      )
      by <- creator.fold[Option[Creator]](Some(Creator.unrecorded))(_.creator).toRight(EventLine.invalid(line))
    yield EventPlan.Snapshot(
      this
        .into[Event]
        .withFieldConst(_.timeSpan, span)
        .withFieldConst(_.parentId, parentUid.flatMap(ids.get))
        .withFieldConst(
          _.scale,
          EventScale.effective(
            stated = scale,
            kind = kind,
            hasParent = EventScale.HasParent.lifted(parentUid.nonEmpty),
            placeKind = None,
            geometryType = geometry.flatMap(EventScale.geometryTypeOf)
          )
        )
        .withFieldConst(_.scaleStated, if scale.nonEmpty then Event.ScaleStated.Stated else Event.ScaleStated.Inferred)
        .withFieldConst(_.tier, Event.Tier.Attested)
        .withFieldConst(_.precision, EventPrecision.of(EventPrecision.uncertainty(span, plusMinus)))
        .withFieldConst(_.names, names.getOrElse(Vector.empty))
        .withFieldConst(_.geometry, geometry)
        .withFieldConst(_.creator, Some(by))
        .withFieldConst(_.createdAt, None)
        .transform,
      Carried.Mark(uid, origin, updatedAt, by),
      parentUid = parentUid,
      datings.map(value =>
        value
          .into[Event.Dating]
          .withFieldConst(_.eventId, id)
          .withFieldConst(
            _.timeSpan,
            Event.TimeSpan(
              notBefore = value.notBefore,
              beginBy = value.beginBy,
              endFrom = value.endFrom,
              notAfter = value.notAfter
            )
          )
          .transform
      ),
      edges.map(_.into[EventPlan.Edge].withFieldRenamed(_.dstUid, _.target).transform),
      participants.map(_.into[Event.Participant].withFieldConst(_.eventId, id).transform),
      sourceUid = sourceUid,
      datings.map(value => value.citekey -> value.sourceUid).toMap,
      participants.map(value => (value.actor -> value.role) -> value.sourceUid).toMap
    )

object EventLine:
  private def invalid(line: Bundle.File.Lines): Problems =
    NonEmptyVector.one(Bundle.Refused.InvalidRecord(Kind.Event.entry, line))

  def of(record: EventPlan.Snapshot): Either[Problems, EventLine] = of(record.fields, Map.empty).map { value =>
    value
      .modify(_.sourceUid)
      .setTo(record.sourceUid)
      .modify(_.datings)
      .using(_.map(value => value.modify(_.sourceUid).setTo(record.datingSources.get(value.citekey).flatten)))
      .modify(_.edges)
      .setTo(record.edges.map(_.into[Edge].withFieldRenamed(_.target, _.dstUid).transform))
      .modify(_.participants)
      .using(
        _.map(value =>
          value.modify(_.sourceUid).setTo(record.participantSources.get(value.actor -> value.role).flatten)
        )
      )
  }
  final case class Dating(
      citekey: Event.Citekey,
      sourceUid: Option[Id[Record]],
      notBefore: Option[Year],
      beginBy: Option[Year],
      endFrom: Option[Year],
      notAfter: Option[Year],
      method: Option[Event.Dating.Method],
      note: Option[Event.Dating.Note]
  ) derives KindlingsJsonValueCodec
  final case class Edge(
      dstUid: Id[Record],
      kind: Event.Edge.Kind,
      citekey: Event.Citekey,
      sourceUid: Option[Id[Record]],
      note: Option[Event.Edge.Note]
  ) derives KindlingsJsonValueCodec
  final case class Participant(
      actor: Event.Participant.Actor,
      role: Event.Participant.Role,
      citekey: Option[Event.Citekey],
      sourceUid: Option[Id[Record]]
  ) derives KindlingsJsonValueCodec

  def of(record: EventExchange.Recorded, sources: Map[Event.Citekey, Id[Record]]): Either[Problems, EventLine] =
    record.event.geometry
      .fold[Either[Problems, Option[GeometryHex]]](Right(None))(value =>
        GeometryHex.of(Place.Geometry.lift.carried(value)).map(Some(_))
      )
      .map { geom =>
        record.event
          .into[EventLine]
          .withFieldConst(_.uid, record.mark.uid)
          .withFieldConst(_.origin, record.mark.origin)
          .withFieldComputed(_.notBefore, _.timeSpan.notBefore)
          .withFieldComputed(_.beginBy, _.timeSpan.beginBy)
          .withFieldComputed(_.endFrom, _.timeSpan.endFrom)
          .withFieldComputed(_.notAfter, _.timeSpan.notAfter)
          .withFieldConst(_.geom, geom)
          .withFieldConst(_.parentUid, record.parentUid)
          .withFieldComputed(_.sourceUid, _.citekey.flatMap(sources.get))
          .withFieldConst(
            _.datings,
            record.datings.map(
              _.into[Dating]
                .withFieldComputed(_.sourceUid, value => sources.get(value.citekey))
                .withFieldComputed(_.notBefore, _.timeSpan.notBefore)
                .withFieldComputed(_.beginBy, _.timeSpan.beginBy)
                .withFieldComputed(_.endFrom, _.timeSpan.endFrom)
                .withFieldComputed(_.notAfter, _.timeSpan.notAfter)
                .transform
            )
          )
          .withFieldConst(
            _.edges,
            record.edges.map((edge, uid) =>
              edge
                .into[Edge]
                .withFieldConst(_.dstUid, uid)
                .withFieldComputed(_.sourceUid, value => sources.get(value.citekey))
                .transform
            )
          )
          .withFieldConst(
            _.participants,
            record.participants.map(
              _.into[Participant]
                .withFieldComputed(_.sourceUid, _.citekey.flatMap(sources.get))
                .transform
            )
          )
          .withFieldConst(_.updatedAt, record.mark.updated)
          .withFieldComputed(_.scale, value => Option.when(value.scaleStated == Event.ScaleStated.Stated)(value.scale))
          .withFieldComputed(_.names, value => Option.when(value.names.nonEmpty)(value.names))
          .withFieldConst(_.rev, None)
          .withFieldConst(_.creator, Some(StoredCreator.of(record.mark.creator)))
          .transform
      }
