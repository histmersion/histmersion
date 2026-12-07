package com.histmersion.util.jobs.stored

import com.augustnagro.magnum.{sql, DbCodec, Frag}
import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, JsonReaderException}
import com.histmersion.domain.kernel.creator.Creator
import com.histmersion.domain.kernel.entity.Id
import com.histmersion.kernel.boundary.db.NewtypeDb.given
import com.histmersion.util.database.stored.StoredCreator
import com.histmersion.util.jobs.Job
import com.histmersion.util.jobs.verified.Stage
import com.histmersion.util.nonempty.NonEmptyVector
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec

final case class JobRow(
    id: Id[Job],
    kind: Job.Kind,
    status: String,
    progress: Option[Job.Progress],
    created: Job.Time,
    updated: Job.Time,
    error: Option[String],
    creator: String,
    params: String,
    detail: Option[String],
    result: Option[String],
    citekey: Option[String],
    sha256: Option[String],
    acquireItem: Option[Int]
) derives DbCodec:
  def errorReadable: JobRow.Error = error match
    case None                                                      => JobRow.Error.Absent
    case Some(document) if StoredEntry.entries(document).isDefined => JobRow.Error.Entries
    case Some(_)                                                   => JobRow.Error.Unreadable

  def stage: Option[Stage] = StoredStage.read(status).map(_.stage)

  def recordedCreator: Option[Creator] = StoredCreator.read(creator)

  def unreadable: Vector[JobRow.Column] =
    Vector(
      Option.when(errorReadable == JobRow.Error.Unreadable)(JobRow.Column.Error),
      Option.when(recordedCreator.isEmpty)(JobRow.Column.Creator),
      Option.when(!JobRow.isObject(params))(JobRow.Column.Params),
      Option.when(!detail.forall(JobRow.isObject))(JobRow.Column.Detail),
      Option.when(!result.forall(JobRow.isObject))(JobRow.Column.Result)
    ).flatten

  def job: Option[Job] =
    for
      stored <- stage
      by <- recordedCreator
    yield Job(
      id = id,
      kind = kind,
      stage = stored,
      progress = progress,
      creator = by,
      created = created,
      updated = updated,
      detail = detail.map(Job.Detail.lifted),
      problems = error
        .flatMap(StoredEntry.entries)
        .flatMap(entries =>
          NonEmptyVector.from(
            entries.map(entry =>
              Job.Entry(
                group = Job.Entry.Group.lift.rewrapped(entry.group),
                `case` = Job.Entry.Case.lift.rewrapped(entry.`case`),
                text = Job.Entry.Text.lift.rewrapped(entry.text)
              )
            )
          )
        )
    )

object JobRow:
  def selected: Frag =
    sql"""SELECT id::uuid, kind, status, progress, created_at, updated_at, error::text, creator::text, params::text,
                 detail::text, result::text, citekey, sha256, acquire_item
            FROM jobs"""

  enum Error derives CanEqual:
    case Absent, Entries, Unreadable

  enum Column derives CanEqual:
    case Error, Creator, Params, Detail, Result

  private def isObject(document: String): Boolean =
    try readFromString[Json](document).isObject
    catch case _: JsonReaderException => false
