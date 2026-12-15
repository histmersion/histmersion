package com.histmersion
package domain.catalogue.stored.exchange

import domain.catalogue.events.Event
import domain.catalogue.exchange.CatalogueAuxiliary
import domain.catalogue.places.Place
import domain.catalogue.stored.{CandidatePassageJson, CatalogueRecordJson, CorrectionJson}
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import domain.kernel.time.Year
import kernel.boundary.json.NewtypeJson.given
import util.data.exchange.Bundle
import util.identity.Record

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.jsoniterderivation.annotations.named
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import io.scalaland.chimney.dsl.*

object CatalogueLine:
  final case class Revision(rev: Option[Bundle.Digest]) derives KindlingsJsonValueCodec
  final case class PlaceAlias(alias: Place.Alias.Alias, placeUid: Id[Record], createdAt: Bundle.Time)
      derives KindlingsJsonValueCodec
  final case class EventAlias(alias: Event.Id, eventUid: Id[Record], createdAt: Bundle.Time)
      derives KindlingsJsonValueCodec
  final case class SiteType(
      placeId: Place.Id,
      @named("siteType") value: Option[Place.Entry.SiteType],
      checkedAt: Option[Bundle.Time]
  ) derives KindlingsJsonValueCodec
  final case class Catalogue(
      eventUid: Id[Record],
      provider: Event.Catalogue,
      providerId: Event.CatalogueRecord.ProviderId,
      url: Option[Event.CatalogueRecord.Url],
      label: Event.Label,
      kind: Event.Kind,
      notBefore: Option[Year],
      beginBy: Option[Year],
      endFrom: Option[Year],
      notAfter: Option[Year],
      lat: Option[Place.Lat],
      lon: Option[Place.Lon],
      vei: Option[Event.CatalogueRecord.Vei],
      magnitude: Option[Event.CatalogueRecord.Magnitude],
      deaths: Option[Event.CatalogueRecord.Deaths],
      historicity: Event.Historicity,
      record: Json,
      retrievedAt: Bundle.Time
  ) derives KindlingsJsonValueCodec
  final case class Correction(
      targetKind: Event.Correction.TargetKind,
      targetId: Event.Correction.TargetId,
      @named("targetUid") eventUid: Option[Id[Record]],
      field: Event.Correction.Field.Wire,
      value: Json,
      upstream: Option[Event.Catalogue],
      upstreamValue: Json,
      upstreamNow: Option[Json],
      status: Event.Correction.Status.Wire,
      createdAt: Event.Correction.CreatedAt,
      updatedAt: Bundle.Time,
      checkedAt: Option[Event.Correction.CheckedAt]
  ) derives KindlingsJsonValueCodec
  final case class Candidate(
      eventUid: Id[Record],
      sourceUid: Id[Record],
      citekey: Event.Citekey,
      score: Event.Candidate.Score,
      status: Event.Candidate.Status.Wire,
      findings: Vector[Event.Candidate.Finding],
      passages: Json,
      reasons: Vector[Event.Candidate.Reason],
      computedAt: Bundle.Time
  ) derives KindlingsJsonValueCodec
  final case class Check(eventUid: Id[Record], checkedAt: Bundle.Time) derives KindlingsJsonValueCodec
  final case class Clock(
      updatedAt: Option[Bundle.Time],
      createdAt: Option[Bundle.Time],
      retrievedAt: Option[Bundle.Time],
      computedAt: Option[Bundle.Time],
      checkedAt: Option[Bundle.Time]
  ) derives KindlingsJsonValueCodec:
    def latest: Option[Bundle.Time] =
      (updatedAt.toVector ++ createdAt ++ retrievedAt ++ computedAt ++ checkedAt).maxOption

  def placeAlias(value: CatalogueAuxiliary.PlaceAlias): PlaceAlias =
    value.value
      .into[PlaceAlias]
      .withFieldConst(_.placeUid, value.placeUid)
      .withFieldConst(_.createdAt, value.createdAt)
      .transform

  def eventAlias(value: CatalogueAuxiliary.EventAlias): EventAlias = value.into[EventAlias].transform
  def siteType(value: CatalogueAuxiliary.SiteType): SiteType = value.into[SiteType].transform
  def check(value: CatalogueAuxiliary.Check): Check = value.into[Check].transform

  def catalogue(value: CatalogueAuxiliary.Catalogue): Catalogue =
    value.record
      .into[Catalogue]
      .withFieldConst(_.eventUid, value.eventUid)
      .withFieldConst(_.retrievedAt, value.retrievedAt)
      .withFieldComputed(_.notBefore, _.timeSpan.notBefore)
      .withFieldComputed(_.beginBy, _.timeSpan.beginBy)
      .withFieldComputed(_.endFrom, _.timeSpan.endFrom)
      .withFieldComputed(_.notAfter, _.timeSpan.notAfter)
      .withFieldComputed(_.record, value => readFromString[Json](CatalogueRecordJson.written(value)))
      .transform

  def correction(value: CatalogueAuxiliary.Corrected): Either[Problems, Correction] =
    for
      written <- CorrectionJson.carried(value.value.value)
      upstream <- CorrectionJson.carried(value.value.upstreamValue)
      current <- value.value.upstreamNow.fold[Either[Problems, Option[Json]]](Right(None))(value =>
        CorrectionJson.carried(value).map(text => Some(Json.fromString(text)))
      )
    yield value.value
      .into[Correction]
      .withFieldConst(_.eventUid, value.eventUid)
      .withFieldConst(_.updatedAt, value.updatedAt)
      .withFieldComputed(_.field, _.field.wire)
      .withFieldConst(_.value, Json.fromString(written))
      .withFieldConst(_.upstreamValue, Json.fromString(upstream))
      .withFieldConst(_.upstreamNow, current)
      .withFieldComputed(_.status, _.status.wire)
      .transform

  def candidate(value: CatalogueAuxiliary.Candidate, sourceUid: Id[Record]): Candidate =
    value.value
      .into[Candidate]
      .withFieldConst(_.eventUid, value.eventUid)
      .withFieldConst(_.sourceUid, sourceUid)
      .withFieldConst(_.computedAt, value.computedAt)
      .withFieldComputed(_.status, _.status.wire)
      .withFieldComputed(_.passages, value => readFromString[Json](CandidatePassageJson.written(value.passages)))
      .transform
