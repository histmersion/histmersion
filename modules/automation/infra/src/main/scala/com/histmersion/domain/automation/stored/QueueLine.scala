package com.histmersion
package domain.automation.stored

import domain.automation.worklists.QueueItem
import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import kernel.boundary.json.NewtypeJson.given
import util.data.exchange.{Bundle, Carried}
import util.database.stored.StoredCreator
import util.identity.{Origin, Record}

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import io.scalaland.chimney.dsl.*

final case class QueueLine(
    uid: Id[Record],
    origin: Id[Origin],
    list: QueueItem.Word,
    text: QueueItem.Text,
    topic: Option[QueueItem.Topic],
    status: QueueItem.Word,
    reason: Option[QueueItem.Reason],
    createdAt: Bundle.Time,
    doneAt: Option[Bundle.Time],
    updatedAt: Bundle.Time,
    rev: Option[Bundle.Digest],
    creator: Option[StoredCreator]
) derives KindlingsJsonValueCodec:
  def model: Option[QueueItem] =
    for
      knownList <- QueueItem.List.read(list)
      knownStatus <- QueueItem.Status.read(status)
      by <- creator.fold(Some(Creator.unrecorded))(_.creator)
    yield this
      .into[QueueItem]
      .withFieldConst(_.id, QueueItem.Id(0))
      .withFieldConst(_.mark, Carried.Mark(uid, origin, updatedAt, by))
      .withFieldConst(_.list, knownList)
      .withFieldConst(_.status, knownStatus)
      .withFieldConst(
        _.actor,
        Some(if topic.contains(QueueItem.Topic("agent review")) then QueueItem.Actor.Agents else QueueItem.Actor.Person)
      )
      .withFieldConst(_.goal, None)
      .withFieldConst(_.createdJob, None)
      .withFieldConst(_.closedJob, None)
      .transform

object QueueLine:
  def of(value: QueueItem): QueueLine = value
    .into[QueueLine]
    .withFieldComputed(_.uid, _.mark.uid)
    .withFieldComputed(_.origin, _.mark.origin)
    .withFieldComputed(_.list, _.list.wire)
    .withFieldComputed(_.status, _.status.wire)
    .withFieldComputed(_.updatedAt, _.mark.updated)
    .withFieldConst(_.rev, None)
    .withFieldComputed(_.creator, row => Some(StoredCreator.of(row.mark.creator)))
    .transform
