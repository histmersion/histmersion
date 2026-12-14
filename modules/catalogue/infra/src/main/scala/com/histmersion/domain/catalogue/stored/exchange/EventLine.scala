package com.histmersion
package domain.catalogue.stored.exchange

import domain.catalogue.events.{Event, EventExchange}
import domain.catalogue.places.Place
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import domain.kernel.time.Year
import kernel.boundary.json.NewtypeJson.given
import util.data.exchange.Bundle
import util.database.stored.StoredCreator
import util.identity.{Origin, Record}

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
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
) derives KindlingsJsonValueCodec

object EventLine:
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
