package com.histmersion
package domain.automation.stored

import domain.automation.worklists.QueueItem
import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import util.data.exchange.{Bundle, Carried}
import util.database.stored.StoredCreator
import util.identity.{Origin, Record}

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import io.github.iltotore.iron.constraint.any.Pure
import io.scalaland.chimney.dsl.*

import java.time.{Instant, ZoneOffset}
import java.time.format.DateTimeFormatter
import java.util.Locale

import scala.util.Try

final case class QueueLine(
    uid: Id[Record],
    origin: Id[Origin],
    list: QueueItem.Word,
    text: QueueItem.Text,
    topic: Option[QueueItem.Topic],
    status: QueueItem.Word,
    reason: Option[QueueItem.Reason],
    createdAt: QueueLine.Time,
    doneAt: Option[QueueLine.Time],
    updatedAt: Bundle.Time,
    rev: Option[Bundle.Digest],
    creator: Option[StoredCreator]
) derives KindlingsJsonValueCodec:
  def model: Option[QueueItem] =
    for
      knownList <- QueueItem.List.read(list)
      knownStatus <- QueueItem.Status.read(status)
      by <- creator.fold(Some(Creator.unrecorded))(_.creator)
      created <- createdAt.time
      done <- doneAt.fold[Option[Option[Bundle.Time]]](Some(None))(_.time.map(Some(_)))
    yield this
      .into[QueueItem]
      .withFieldConst(_.id, QueueItem.Id(0))
      .withFieldConst(_.mark, Carried.Mark(uid, origin, updatedAt, by))
      .withFieldConst(_.list, knownList)
      .withFieldConst(_.status, knownStatus)
      .withFieldConst(_.createdAt, created)
      .withFieldConst(_.doneAt, done)
      .withFieldConst(
        _.actor,
        Some(if topic.contains(QueueItem.Topic("agent review")) then QueueItem.Actor.Agents else QueueItem.Actor.Person)
      )
      .withFieldConst(_.goal, None)
      .withFieldConst(_.createdJob, None)
      .withFieldConst(_.closedJob, None)
      .transform

object QueueLine:
  type Time = Time.T
  object Time extends Newtype[String, Pure]:
    extension (value: Time) def time: Option[Bundle.Time] = Try(Instant.parse(unwrap(value))).toOption.map(Moment.time)
    def of(value: Bundle.Time): Time = carry(Moment.written(value))

  private object Moment extends Newtype[Instant, Pure]:
    def time(value: Instant): Bundle.Time = Bundle.Time.lift.carried(carry(value))
    def written(value: Bundle.Time): String = DateTimeFormatter
      .ofPattern("uuuu-MM-dd'T'HH:mm:ss.SSSSSS'Z'", Locale.ROOT)
      .withZone(ZoneOffset.UTC)
      .format(unwrap(lift.carried(value)))

  def of(value: QueueItem): QueueLine = value
    .into[QueueLine]
    .withFieldComputed(_.uid, _.mark.uid)
    .withFieldComputed(_.origin, _.mark.origin)
    .withFieldComputed(_.list, _.list.wire)
    .withFieldComputed(_.status, _.status.wire)
    .withFieldComputed(_.createdAt, row => Time.of(row.createdAt))
    .withFieldComputed(_.doneAt, _.doneAt.map(Time.of))
    .withFieldComputed(_.updatedAt, _.mark.updated)
    .withFieldConst(_.rev, None)
    .withFieldComputed(_.creator, row => Some(StoredCreator.of(row.mark.creator)))
    .transform
