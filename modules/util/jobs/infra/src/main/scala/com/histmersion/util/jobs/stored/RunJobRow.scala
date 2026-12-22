package com.histmersion
package util.jobs.stored

import domain.kernel.entity.Id
import kernel.boundary.db.NewtypeDb.given
import kernel.boundary.db.TextArrayDb.given
import util.database.Schema
import util.database.stored.StoredCreator
import util.jobs.RunJobs

import com.augustnagro.magnum.DbCodec
import hearth.kindlings.optics.syntax.*
import io.scalaland.chimney.dsl.*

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
    detail: Option[StoredStarter.Document],
    version: Option[RunJobs.Version],
    targetKind: Option[RunJobs.TargetKind],
    citekey: Option[RunJobs.Citekey],
    model: Option[RunJobs.Model],
    budgetUsd: Option[RunJobs.BudgetUsd],
    budgetTokens: Option[RunJobs.BudgetTokens],
    acquireItem: Option[RunJobs.AcquireItem],
    goal: Option[RunJobs.Goal],
    parent: Option[Id[RunJobs.Row]],
    origin: Option[RunJobs.Origin],
    manager: Option[RunJobs.Manager],
    managerItem: Option[RunJobs.ManagerItem],
    progress: Option[RunJobs.Progress],
    error: Option[RunJobs.Entries],
    warnings: Vector[RunJobs.Warning],
    result: Option[RunJobs.Document],
    resumeAt: Option[RunJobs.Stamp],
    heartbeat: Option[RunJobs.Stamp]
) derives DbCodec:
  def decoded: Either[Schema.Column, RunJobs.Row] =
    for
      by <- StoredCreator.read(creator).toRight(Schema.Column("creator"))
      context <- detail
        .fold[Option[StoredStarter.Decoded]](Some(StoredStarter.Decoded(principal = None, continuation = None)))(
          StoredStarter.Document.decoded
        )
        .toRight(Schema.Column("detail"))
      entries <- error.fold[Either[Schema.Column, Option[RunJobs.Entries]]](Right(None))(document =>
        StoredEntry.canonical(RunJobs.Entries.text(document)).map(Some(_)).toRight(Schema.Column("error"))
      )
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
      starter = context.principal,
      specification = this.transformInto[RunJobs.Specification],
      observed = this
        .into[RunJobs.Observed]
        .withFieldConst(_.continuation, context.continuation)
        .transform
        .modify(_.error)
        .setTo(entries)
    )
