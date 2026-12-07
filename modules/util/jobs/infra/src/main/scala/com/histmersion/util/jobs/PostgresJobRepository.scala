package com.histmersion.util.jobs

import com.augustnagro.magnum.{sql, Frag}
import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
import com.histmersion.domain.kernel.database.{ReadTx, WriteTx}
import com.histmersion.domain.kernel.entity.Id
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.kernel.boundary.db.NewtypeDb.given
import com.histmersion.util.database.{DatabaseProblem, Schema}
import com.histmersion.util.database.Sql.{rows, written}
import com.histmersion.util.database.stored.StoredCreator
import com.histmersion.util.jobs.stored.{JobRow, JobTable, StoredEntry, StoredStage}
import com.histmersion.util.jobs.verified.Stage
import com.histmersion.util.nonempty.NonEmptyVector
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec

final class PostgresJobRepository extends Job.Repository:
  private def columns: Frag = JobRow.selected

  def insert(job: Job)(using WriteTx): Either[Problems, Job] =
    counted(
      job,
      sql"""INSERT INTO jobs (id, kind, status, progress, created_at, updated_at, creator, detail)
            VALUES (${job.id}::text, ${job.kind}, ${wire(job.stage)}, ${job.progress}, ${job.created}, ${job.updated},
                    ${StoredCreator.written(job.creator)}::jsonb, ${job.detail}::jsonb)""".update.written
    )

  def find(job: Id[Job])(using ReadTx): Either[Problems, Option[Job]] =
    sql"$columns WHERE id = $job::text".query[JobRow].rows.flatMap(decoded)

  def locked(job: Id[Job])(using WriteTx): Either[Problems, Option[Job]] =
    sql"$columns WHERE id = $job::text FOR UPDATE".query[JobRow].rows.flatMap(decoded)

  def unfinished(kind: Job.Kind)(using WriteTx): Either[Problems, Vector[Job]] =
    sql"$columns WHERE kind = $kind AND status IN ('queued', 'running') ORDER BY id FOR UPDATE"
      .query[JobRow]
      .rows
      .flatMap { rows =>
        rows.foldLeft[Either[Problems, Vector[Job]]](Right(Vector.empty)) { (prior, row) =>
          for
            jobs <- prior
            job <- decoded(Vector(row))
          yield jobs ++ job
        }
      }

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

  def concluded(concluded: Job, from: Stage)(using WriteTx): Either[Problems, Job] =
    counted(
      concluded,
      sql"""UPDATE jobs SET status = ${wire(concluded.stage)}, progress = ${concluded.progress}, error = ${written(
          concluded.problems
        )}::jsonb, updated_at = ${concluded.updated}
             WHERE id = ${concluded.id}::text AND status = ${wire(from)}""".update.written
    )

  def detailed(job: Job)(using WriteTx): Either[Problems, Job] =
    counted(
      job,
      sql"UPDATE jobs SET detail = ${job.detail}::jsonb, updated_at = ${job.updated} WHERE id = ${job.id}::text AND status = ${wire(job.stage)}".update.written
    )

  def counts(using ReadTx): Either[Problems, Vector[(Stage, Job.Count)]] =
    sql"SELECT status, count(*)::int FROM jobs WHERE kind <> ${JobTable.runs} GROUP BY status"
      .query[(String, Job.Count)]
      .rows
      .map(_.flatMap((status, count) => StoredStage.read(status).map(stored => stored.stage -> count)))

  private def written(problems: Option[NonEmptyVector[Job.Entry]]): String =
    problems match
      case None          => "null"
      case Some(entries) =>
        writeToString(
          entries.toVector.map(entry =>
            StoredEntry(
              group = StoredEntry.Group.lift.rewrapped(entry.group),
              `case` = StoredEntry.Case.lift.rewrapped(entry.`case`),
              data = Json.obj(),
              text = StoredEntry.Text.lift.rewrapped(entry.text)
            )
          )
        )(using summon[KindlingsJsonValueCodec[Vector[StoredEntry]]])

  private def counted(job: Job, count: Int): Either[Problems, Job] =
    if count == 1 then Right(job) else Left(NonEmptyVector.one(Job.Problem.Moved(job.id)))

  private def decoded(found: Vector[JobRow]): Either[Problems, Option[Job]] =
    found.headOption match
      case None      => Right(None)
      case Some(row) =>
        row.job match
          case Some(job) => Right(Some(job))
          case None      =>
            val column = if row.stage.isEmpty then status else creator
            Left(NonEmptyVector.one(DatabaseProblem.Unreadable(table = jobs, column = column)))

  private def jobs: Schema.Table = Schema.Table("jobs")
  private def status: Schema.Column = Schema.Column("status")
  private def creator: Schema.Column = Schema.Column("creator")

  private def wire(stage: Stage): String = stored(stage).wire

  private def stored(stage: Stage): StoredStage = stage match
    case Stage.Queued    => StoredStage.Queued
    case Stage.Running   => StoredStage.Running
    case Stage.Paused    => StoredStage.Paused
    case Stage.Done      => StoredStage.Done
    case Stage.Failed    => StoredStage.Failed
    case Stage.Cancelled => StoredStage.Cancelled
