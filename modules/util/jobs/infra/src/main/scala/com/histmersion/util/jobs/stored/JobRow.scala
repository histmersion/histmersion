package com.histmersion.util.jobs.stored

import com.augustnagro.magnum.{sql, DbCodec, Frag}
import com.histmersion.domain.kernel.creator.Creator
import com.histmersion.domain.kernel.entity.Id
import com.histmersion.kernel.boundary.db.NewtypeDb.given
import com.histmersion.util.database.stored.StoredCreator
import com.histmersion.util.jobs.Job
import com.histmersion.util.jobs.verified.Stage

final case class JobRow(
    id: Id[Job],
    kind: Job.Kind,
    status: String,
    progress: Option[Job.Progress],
    created: Job.Time,
    updated: Job.Time,
    error: Option[String],
    creator: String
) derives DbCodec:
  def errorReadable: JobRow.Error = error match
    case None                                                      => JobRow.Error.Absent
    case Some(document) if StoredEntry.entries(document).isDefined => JobRow.Error.Entries
    case Some(_)                                                   => JobRow.Error.Unreadable

  def stage: Option[Stage] = StoredStage.values.find(stored => stored.wire == status).map(_.stage)

  def recordedCreator: Option[Creator] = StoredCreator.read(creator)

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
      updated = updated
    )

object JobRow:
  def selected: Frag =
    sql"SELECT id::uuid, kind, status, progress, created_at, updated_at, error::text, creator::text FROM jobs"

  enum Error derives CanEqual:
    case Absent, Entries, Unreadable
