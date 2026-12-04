package com.histmersion.util.jobs

import com.augustnagro.magnum.{sql, Frag}
import com.histmersion.domain.kernel.database.{ReadTx, WriteTx}
import com.histmersion.domain.kernel.entity.Id
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.kernel.boundary.db.NewtypeDb.given
import com.histmersion.util.database.{DatabaseProblem, Schema}
import com.histmersion.util.database.Sql.{rows, written}
import com.histmersion.util.jobs.stored.{JobRow, StoredCreator, StoredStage}
import com.histmersion.util.jobs.verified.Stage
import com.histmersion.util.nonempty.NonEmptyVector

final class PostgresJobRepository extends Job.Repository:
  private val columns: Frag =
    sql"SELECT id::uuid, kind, status, progress, created_at, updated_at FROM jobs"

  def insert(job: Job)(using WriteTx): Either[Problems, Job] =
    counted(
      job,
      sql"""INSERT INTO jobs (id, kind, status, progress, created_at, updated_at, creator)
            VALUES (${job.id}::text, ${job.kind}, ${wire(job.stage)}, ${job.progress}, ${job.created}, ${job.updated},
                    ${StoredCreator.Unrecorded.document}::jsonb)""".update.written
    )

  def find(job: Id[Job])(using ReadTx): Either[Problems, Option[Job]] =
    decoded(sql"$columns WHERE id = $job::text".query[JobRow].rows)

  def locked(job: Id[Job])(using WriteTx): Either[Problems, Option[Job]] =
    decoded(sql"$columns WHERE id = $job::text FOR UPDATE".query[JobRow].rows)

  def transition(moved: Job, from: Stage)(using WriteTx): Either[Problems, Job] =
    counted(
      moved,
      sql"""UPDATE jobs SET status = ${wire(moved.stage)}, progress = ${moved.progress}, updated_at = ${moved.updated}
             WHERE id = ${moved.id}::text AND status = ${wire(from)}""".update.written
    )

  def progress(noted: Job)(using WriteTx): Either[Problems, Job] =
    counted(
      noted,
      sql"""UPDATE jobs SET progress = ${noted.progress}, updated_at = ${noted.updated}
             WHERE id = ${noted.id}::text AND status = ${wire(noted.stage)}""".update.written
    )

  private def counted(job: Job, count: Int): Either[Problems, Job] =
    if count == 1 then Right(job) else Left(NonEmptyVector.one(Job.Problem.Moved(job.id)))

  private def decoded(found: Vector[JobRow]): Either[Problems, Option[Job]] =
    found.headOption match
      case None      => Right(None)
      case Some(row) =>
        row.job.map(Some(_)).toRight(NonEmptyVector.one(DatabaseProblem.Unreadable(table = jobs, column = status)))

  private def jobs: Schema.Table = Schema.Table("jobs")
  private def status: Schema.Column = Schema.Column("status")

  private def wire(stage: Stage): String = stored(stage).wire

  private def stored(stage: Stage): StoredStage = stage match
    case Stage.Queued    => StoredStage.Queued
    case Stage.Running   => StoredStage.Running
    case Stage.Paused    => StoredStage.Paused
    case Stage.Done      => StoredStage.Done
    case Stage.Failed    => StoredStage.Failed
    case Stage.Cancelled => StoredStage.Cancelled
