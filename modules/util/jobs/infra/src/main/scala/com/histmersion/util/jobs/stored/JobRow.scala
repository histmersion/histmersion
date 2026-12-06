package com.histmersion.util.jobs.stored

import com.augustnagro.magnum.{sql, DbCodec, Frag}
import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, JsonReaderException}
import com.histmersion.domain.kernel.creator.Creator
import com.histmersion.domain.kernel.entity.Id
import com.histmersion.kernel.boundary.db.NewtypeDb.given
import com.histmersion.util.database.stored.StoredCreator
import com.histmersion.util.jobs.Job
import com.histmersion.util.jobs.verified.Stage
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
    citekey: Option[Job.Context.Citekey],
    sha256: Option[Job.Context.Sha256],
    acquireItem: Option[Job.Context.AcquireItem]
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
      errors <- StoredEntry.errors(error)
    yield Job(
      id = id,
      kind = kind,
      stage = stored,
      progress = progress,
      creator = by,
      created = created,
      updated = updated,
      context = Job.Context(citekey, sha256, acquireItem),
      errors = errors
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
