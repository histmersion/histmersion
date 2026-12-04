package com.histmersion.util.jobs.stored

import com.augustnagro.magnum.{sql, DbCodec, Frag}
import com.histmersion.domain.kernel.entity.Id
import com.histmersion.kernel.boundary.db.NewtypeDb.given
import com.histmersion.util.jobs.Job

final case class JobRow(
    id: Id[Job],
    kind: Job.Kind,
    status: String,
    progress: Option[Job.Progress],
    created: Job.Time,
    updated: Job.Time,
    error: Option[String]
) derives DbCodec:
  def errorReadable: JobRow.Error = error match
    case None                                                      => JobRow.Error.Absent
    case Some(document) if StoredEntry.entries(document).isDefined => JobRow.Error.Entries
    case Some(_)                                                   => JobRow.Error.Unreadable

  def job: Option[Job] =
    StoredStage.values
      .find(stored => stored.wire == status)
      .map(stored =>
        Job(id = id, kind = kind, stage = stored.stage, progress = progress, created = created, updated = updated)
      )

object JobRow:
  def selected: Frag = sql"SELECT id::uuid, kind, status, progress, created_at, updated_at, error::text FROM jobs"

  enum Error derives CanEqual:
    case Absent, Entries, Unreadable
