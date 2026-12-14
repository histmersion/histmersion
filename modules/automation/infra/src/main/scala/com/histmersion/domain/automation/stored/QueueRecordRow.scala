package com.histmersion
package domain.automation.stored

import domain.automation.subjects.Goal
import domain.automation.worklists.QueueItem
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import util.data.exchange.{Bundle, Carried}
import util.database.{DatabaseProblem, Schema}
import util.database.stored.StoredCreator
import util.identity.{Origin, Record}
import util.nonempty.NonEmptyVector

import com.augustnagro.magnum.{sql, Frag}

final case class QueueRecordRow(
    id: QueueItem.Id,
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
    creator: String,
    actor: Option[QueueItem.Word],
    goal: Option[Goal.Slug],
    createdJob: Option[QueueItem.Job],
    closedJob: Option[QueueItem.Job]
):
  def model: Either[Problems, QueueItem] =
    for
      knownList <- QueueItem.List.read(list).toRight(QueueRecordRow.invalid(Schema.Column("list")))
      knownStatus <- QueueItem.Status.read(status).toRight(QueueRecordRow.invalid(Schema.Column("status")))
      by <- StoredCreator.read(creator).toRight(QueueRecordRow.invalid(Schema.Column("creator")))
      who <- actor match
        case None        => Right(None)
        case Some(value) =>
          QueueItem.Actor.read(value).map(Some(_)).toRight(QueueRecordRow.invalid(Schema.Column("actor")))
    yield QueueItem(
      id,
      Carried.Mark(uid, origin, updatedAt, by),
      knownList,
      text,
      topic,
      knownStatus,
      reason,
      createdAt,
      doneAt,
      who,
      goal,
      createdJob = createdJob,
      closedJob = closedJob
    )

object QueueRecordRow:
  type Columns = (
      (QueueItem.Id, Id[Record], Id[Origin], QueueItem.Word),
      (QueueItem.Text, Option[QueueItem.Topic], QueueItem.Word, Option[QueueItem.Reason]),
      (Bundle.Time, Option[Bundle.Time], Bundle.Time, String),
      (Option[QueueItem.Word], Option[Goal.Slug], Option[QueueItem.Job], Option[QueueItem.Job])
  )
  def fromTuple(value: Columns): QueueRecordRow = QueueRecordRow(
    value._1._1,
    value._1._2,
    value._1._3,
    list = value._1._4,
    value._2._1,
    value._2._2,
    status = value._2._3,
    value._2._4,
    createdAt = value._3._1,
    value._3._2,
    updatedAt = value._3._3,
    value._3._4,
    value._4._1,
    value._4._2,
    createdJob = value._4._3,
    closedJob = value._4._4
  )
  def invalid(column: Schema.Column): Problems =
    NonEmptyVector.one(DatabaseProblem.Unreadable(Schema.Table("queue_items"), column))
  def selected: Frag =
    sql"""SELECT id, uid, origin, list, text, topic, status, reason, created_at, done_at, updated_at, creator::text, actor, goal_slug, created_job, closed_job FROM queue_items"""
