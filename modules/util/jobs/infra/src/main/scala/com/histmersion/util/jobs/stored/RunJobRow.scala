package com.histmersion
package util.jobs.stored

import domain.kernel.entity.Id
import kernel.boundary.db.NewtypeDb.given
import util.database.stored.StoredCreator
import util.jobs.RunJobs

import com.augustnagro.magnum.DbCodec

final private[jobs] case class RunJobRow(
    id: Id[RunJobs.Row],
    status: RunJobs.Status,
    pipeline: RunJobs.Pipeline,
    target: RunJobs.Target,
    params: RunJobs.Document,
    dry: Boolean,
    creator: String,
    created: RunJobs.Stamp,
    updated: RunJobs.Stamp
) derives DbCodec:
  def decoded: Option[RunJobs.Row] = StoredCreator.read(creator).map { by =>
    RunJobs.Row(
      id,
      status,
      pipeline,
      target,
      params,
      if dry then RunJobs.Dry.Yes else RunJobs.Dry.No,
      by,
      created = created,
      updated = updated
    )
  }
