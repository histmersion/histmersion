package com.histmersion
package util.jobs

import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import kernel.boundary.db.NewtypeDb.given
import util.database.{DatabaseProblem, Schema}
import util.database.Sql.{rows, written}
import util.database.stored.StoredCreator
import util.jobs.stored.{JobRow, JobTable, StoredEntry, StoredStage}
import util.jobs.verified.Stage
import util.nonempty.NonEmptyVector

import com.augustnagro.magnum.{sql, Frag}
import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.jsoniterjson.Json

final class PostgresJobRepository extends Job.Repository:
  private def columns: Frag = JobRow.selected

  def insert(job: Job)(using WriteTx): Either[Problems, Job] =
    counted(
      job,
      sql"""INSERT INTO jobs (id, kind, status, progress, created_at, updated_at, creator, detail, result, sha256)
            VALUES (${job.id}::text, ${job.kind}, ${wire(job.stage)}, ${job.progress}, ${job.created}, ${job.updated},
                    ${StoredCreator.column(
          job.creator
        )}, ${job.detail}::jsonb, ${job.output.result}::jsonb, ${job.output.sha256})""".update.written
    )

  def find(job: Id[Job])(using ReadTx): Either[Problems, Option[Job]] =
    sql"$columns WHERE id = $job::text".query[JobRow].rows.flatMap(decoded)

  def locked(job: Id[Job])(using WriteTx): Either[Problems, Option[Job]] =
    sql"$columns WHERE id = $job::text FOR UPDATE".query[JobRow].rows.flatMap(decoded)

  def unfinished(kind: Job.Kind)(using WriteTx): Either[Problems, Vector[Job]] =
    sql"$columns WHERE kind = $kind AND status IN ('queued', 'running') ORDER BY id COLLATE \"C\" FOR UPDATE"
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

  def completed(kind: Job.Kind)(using ReadTx): Either[Problems, Vector[Job]] =
    sql"""$columns WHERE kind = $kind AND status = ${wire(Stage.Done)}
          ORDER BY updated_at DESC, id COLLATE "C" DESC"""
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
      sql"UPDATE jobs SET detail = ${job.detail}::jsonb, result = ${job.output.result}::jsonb, sha256 = ${job.output.sha256}, updated_at = ${job.updated} WHERE id = ${job.id}::text AND status = ${wire(job.stage)}".update.written
    )

  def counts(using ReadTx): Either[Problems, Vector[(Stage, Job.Count)]] =
    sql"SELECT status, count(*)::int FROM jobs WHERE kind <> ${JobTable.runs} GROUP BY status"
      .query[(String, Job.Count)]
      .rows
      .map(_.flatMap((status, count) => StoredStage.read(status).map(stored => stored.stage -> count)))

  def kinds(using ReadTx): Either[Problems, Vector[Job.KindCount]] =
    sql"""SELECT kind, count(*)::int FROM jobs GROUP BY kind ORDER BY kind COLLATE "C""""
      .query[(Job.Kind, Job.Count)]
      .rows
      .map(_.map((kind, count) => Job.KindCount(kind, count)))

  def page(query: Job.Query)(using ReadTx): Either[Problems, Vector[Job]] =
    val kind = query.kind.fold(sql"")(wanted => sql" AND kind = $wanted")
    val stage = query.stage.fold(sql"")(wanted => sql" AND status = ${wire(wanted)}")
    val before = query.before.fold(sql"")(cursor => sql""" AND created_at <= ${cursor.created}
                  AND (created_at < ${cursor.created}
                       OR (created_at = ${cursor.created} AND id COLLATE "C" < ${cursor.id}::text))""")
    val since = query.since.fold(sql"")(start => sql" AND created_at >= $start")
    val until = query.until.fold(sql"")(end => sql" AND created_at < $end")
    val subject = query.subject.fold(sql"")(text => sql""" AND (detail::text ILIKE ${containing(text)} ESCAPE '#'
                  OR id LIKE (${escaped(text)} || '%') ESCAPE '#')""")
    sql"""$columns WHERE kind <> ${JobTable.runs}$kind$stage$before$since$until$subject
          ORDER BY created_at DESC, id COLLATE "C" DESC LIMIT ${query.limit.andOne}"""
      .query[JobRow]
      .rows
      .flatMap(rows =>
        rows.foldLeft[Either[Problems, Vector[Job]]](Right(Vector.empty)) { (prior, row) =>
          for
            jobs <- prior
            job <- decoded(Vector(row))
          yield jobs ++ job
        }
      )

  private def escaped(text: Job.Subject): Frag =
    sql"replace(replace(replace(lower($text::text), '#', '##'), '%', '#%'), '_', '#_')"

  private def containing(text: Job.Subject): Frag = sql"('%' || ${escaped(text)} || '%')"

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
