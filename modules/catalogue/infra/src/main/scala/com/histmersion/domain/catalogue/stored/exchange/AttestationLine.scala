package com.histmersion
package domain.catalogue.stored.exchange

import domain.catalogue.events.Event
import domain.catalogue.evidence.{Attestation, AttestationExchange}
import domain.kernel.entity.Id
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import util.data.exchange.Bundle
import util.database.stored.StoredCreator
import util.identity.{Origin, Record}

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import io.github.iltotore.iron.constraint.any.Pure
import io.scalaland.chimney.dsl.*

import java.time.{Instant, ZoneOffset}
import java.time.format.DateTimeFormatter
import java.util.Locale

final case class AttestationLine(
    uid: Id[Record],
    origin: Id[Origin],
    sourceUid: Id[Record],
    targetType: Attestation.TargetType.Raw,
    targetId: Attestation.TargetId,
    targetUid: Option[Id[Record]],
    quote: Option[Attestation.Quote],
    prefix: Option[Attestation.Prefix],
    suffix: Option[Attestation.Suffix],
    charStart: Option[Attestation.CharStart],
    charEnd: Option[Attestation.CharEnd],
    chunkOrd: Option[Attestation.ChunkOrd],
    page: Option[Attestation.PageLabel],
    canvas: Option[Attestation.Canvas],
    xywh: Option[Attestation.Xywh],
    ctsUrn: Option[Attestation.CtsUrn],
    note: Option[Attestation.Note],
    createdAt: Event.CreatedAt,
    updatedAt: Bundle.Time,
    rev: Option[Bundle.Digest],
    creator: Option[StoredCreator]
) derives KindlingsJsonValueCodec

object AttestationLine:
  def of(record: AttestationExchange.Recorded, source: Id[Record], target: Option[Id[Record]]): AttestationLine =
    record.attestation
      .into[AttestationLine]
      .withFieldConst(_.uid, record.mark.uid)
      .withFieldConst(_.origin, record.mark.origin)
      .withFieldConst(_.sourceUid, source)
      .withFieldConst(_.targetUid, target)
      .withFieldComputed(_.targetType, _.targetType.wire)
      .withFieldConst(_.createdAt, Moment.written(record.created))
      .withFieldConst(_.updatedAt, record.mark.updated)
      .withFieldConst(_.rev, None)
      .withFieldConst(_.creator, Some(StoredCreator.of(record.mark.creator)))
      .transform

  private object Moment extends Newtype[Instant, Pure]:
    def written(value: Bundle.Time): Event.CreatedAt = Event.CreatedAt.lifted(
      DateTimeFormatter
        .ofPattern("uuuu-MM-dd'T'HH:mm:ss.SSSSSS'Z'", Locale.ROOT)
        .withZone(ZoneOffset.UTC)
        .format(unwrap(lift.carried(value)))
    )
