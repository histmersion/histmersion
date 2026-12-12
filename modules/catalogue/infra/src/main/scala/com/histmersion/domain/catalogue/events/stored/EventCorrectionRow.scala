package com.histmersion
package domain.catalogue.events.stored

import domain.catalogue.events.Event
import domain.catalogue.stored.CorrectionJson
import domain.kernel.problem.Problems
import util.database.{DatabaseProblem, Schema}
import util.nonempty.NonEmptyVector

final case class EventCorrectionRow(
    id: Event.Correction.Id,
    targetKind: Event.Correction.TargetKind,
    targetId: Event.Correction.TargetId,
    field: Event.Correction.Field.Wire,
    value: String,
    upstreamValue: String,
    status: Event.Correction.Status.Wire,
    upstream: Option[Event.Catalogue],
    upstreamNow: Option[String],
    createdAt: Event.Correction.CreatedAt,
    checkedAt: Option[Event.Correction.CheckedAt],
    label: Option[Event.Correction.Label]
):
  def correction: Either[Problems, Event.Correction] =
    for
      parsedField <- Event.Correction.Field.parse(field).toRight(EventCorrectionRow.unreadable(Schema.Column("field")))
      parsedStatus <-
        Event.Correction.Status.ofWire(status).toRight(EventCorrectionRow.unreadable(Schema.Column("status")))
      parsedValue <- CorrectionJson.decoded(parsedField, value, Schema.Column("value"))
      parsedUpstream <- CorrectionJson.decoded(parsedField, upstreamValue, Schema.Column("upstream_value"))
      parsedNow <- upstreamNow match
        case None           => Right(None)
        case Some(document) => CorrectionJson.decoded(parsedField, document, Schema.Column("upstream_now")).map(Some(_))
    yield Event.Correction(
      id = id,
      targetKind = targetKind,
      targetId = targetId,
      value = parsedValue,
      upstream = upstream,
      upstreamValue = parsedUpstream,
      upstreamNow = parsedNow,
      status = parsedStatus,
      label = label,
      createdAt = createdAt,
      checkedAt = checkedAt
    )

object EventCorrectionRow:
  type Tuple = (
      (Event.Correction.Id, Event.Correction.TargetKind, Event.Correction.TargetId, Event.Correction.Field.Wire),
      (String, String, Event.Correction.Status.Wire, Option[Event.Catalogue]),
      (
          Option[String],
          Event.Correction.CreatedAt,
          Option[Event.Correction.CheckedAt],
          Option[Event.Correction.Label]
      )
  )

  private def unreadable(column: Schema.Column): Problems =
    NonEmptyVector.one(DatabaseProblem.Unreadable(table = Schema.Table("corrections"), column = column))

  def fromTuple(tuple: Tuple): EventCorrectionRow =
    EventCorrectionRow(
      id = tuple._1._1,
      targetKind = tuple._1._2,
      targetId = tuple._1._3,
      field = tuple._1._4,
      value = tuple._2._1,
      upstreamValue = tuple._2._2,
      status = tuple._2._3,
      upstream = tuple._2._4,
      upstreamNow = tuple._3._1,
      createdAt = tuple._3._2,
      checkedAt = tuple._3._3,
      label = tuple._3._4
    )

  def corrections(rows: Vector[Tuple]): Either[Problems, Vector[Event.Correction]] =
    val read = rows.map(row => fromTuple(row).correction)
    NonEmptyVector
      .from(read.flatMap(_.left.toOption.toVector.flatMap(_.toVector)))
      .toLeft(read.flatMap(_.toOption))
