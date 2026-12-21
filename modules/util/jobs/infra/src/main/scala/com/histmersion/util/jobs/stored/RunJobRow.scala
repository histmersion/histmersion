package com.histmersion
package util.jobs.stored

import domain.kernel.entity.Id
import domain.kernel.principal.Principal
import kernel.boundary.db.NewtypeDb.given
import util.database.Schema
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
    updated: RunJobs.Stamp,
    starter: Option[StoredStarter.Document]
) derives DbCodec:
  def decoded: Either[Schema.Column, RunJobs.Row] =
    for
      by <- StoredCreator.read(creator).toRight(Schema.Column("creator"))
      identity <- starter
        .fold[Option[Option[Principal]]](Some(None))(document => StoredStarter.Document.read(document).map(Some(_)))
        .toRight(Schema.Column("detail"))
    yield RunJobs.Row(
      id,
      status,
      pipeline,
      target,
      params,
      if dry then RunJobs.Dry.Yes else RunJobs.Dry.No,
      by,
      created = created,
      updated = updated,
      starter = identity
    )
