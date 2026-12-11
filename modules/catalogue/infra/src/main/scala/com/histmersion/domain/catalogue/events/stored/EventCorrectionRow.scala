package com.histmersion
package domain.catalogue.events.stored

import domain.catalogue.events.Event

final case class EventCorrectionRow(
    id: Event.Correction.Id,
    targetKind: Event.Correction.TargetKind,
    targetId: Event.Correction.TargetId,
    field: Event.Correction.Field,
    value: Event.Correction.Value,
    upstreamValue: Event.Correction.UpstreamValue,
    status: String,
    upstream: Option[Event.Correction.Upstream],
    upstreamNow: Option[Event.Correction.UpstreamNow],
    createdAt: Event.Correction.CreatedAt,
    checkedAt: Option[Event.Correction.CheckedAt],
    label: Option[Event.Correction.Label]
):
  def correction: Option[Event.Correction] =
    Event.Correction.Status.parse(Event.Correction.Status.Raw.lifted(status)).map { parsed =>
      Event.Correction(
        id = id,
        targetKind = targetKind,
        targetId = targetId,
        field = field,
        value = value,
        upstream = upstream,
        upstreamValue = upstreamValue,
        upstreamNow = upstreamNow,
        status = parsed,
        label = label,
        createdAt = createdAt,
        checkedAt = checkedAt
      )
    }

object EventCorrectionRow:
  type Tuple = (
      (Event.Correction.Id, Event.Correction.TargetKind, Event.Correction.TargetId, Event.Correction.Field),
      (Event.Correction.Value, Event.Correction.UpstreamValue, String, Option[Event.Correction.Upstream]),
      (
          Option[Event.Correction.UpstreamNow],
          Event.Correction.CreatedAt,
          Option[Event.Correction.CheckedAt],
          Option[Event.Correction.Label]
      )
  )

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
