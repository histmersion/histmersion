package com.histmersion.domain.library.acquisition.stored

import com.augustnagro.magnum.{sql, DbCodec, Frag}
import com.histmersion.domain.library.acquisition.Worklist
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.kernel.boundary.db.NewtypeDb.given
import com.histmersion.util.database.{DatabaseProblem, Schema}
import com.histmersion.util.database.stored.StoredCreator
import com.histmersion.util.nonempty.NonEmptyVector

final case class WorklistRow(
    id: Worklist.Id,
    text: Worklist.Text,
    topic: Option[Worklist.Topic],
    status: Worklist.Status.Wire,
    reason: Option[Worklist.Reason],
    created: Worklist.Time,
    done: Option[Worklist.Time],
    goal: Option[Worklist.Goal],
    createdBy: Option[Worklist.Job],
    closedBy: Option[Worklist.Job],
    creator: String,
    actor: Option[Worklist.Actor.Wire]
) derives DbCodec:
  def item: Either[Problems, Worklist.Item] =
    for
      status <- Worklist.Status.values.find(_.wire == status).toRight(WorklistRow.unreadable(Schema.Column("status")))
      creator <- StoredCreator.read(creator).toRight(WorklistRow.unreadable(Schema.Column("creator")))
      actor <- actor.fold[Either[Problems, Option[Worklist.Actor]]](Right(None))(raw =>
        Worklist.Actor.values.find(_.wire == raw).toRight(WorklistRow.unreadable(Schema.Column("actor"))).map(Some(_))
      )
    yield Worklist.Item(id, text, topic, status, reason, created, done, goal, createdBy, closedBy, creator, actor)

object WorklistRow:
  def columns: Frag = sql"""id, text, topic, status, reason, created_at, done_at, goal_slug, created_job,
    closed_job, creator::text, actor"""
  def acquire: String = "acquire"
  def unreadable(column: Schema.Column): Problems =
    NonEmptyVector.one(DatabaseProblem.Unreadable(table = Schema.Table("queue_items"), column = column))
  def decoded(rows: Vector[WorklistRow]): Either[Problems, Vector[Worklist.Item]] =
    val read = rows.map(_.item)
    NonEmptyVector
      .from(read.flatMap(_.left.toOption.toVector.flatMap(_.toVector)))
      .toLeft(read.flatMap(_.toOption))
