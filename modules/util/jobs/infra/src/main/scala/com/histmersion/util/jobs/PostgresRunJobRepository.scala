package com.histmersion
package util.jobs

import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import kernel.boundary.db.NewtypeDb.given
import kernel.boundary.db.TextArrayDb.given
import util.database.{DatabaseProblem, Schema}
import util.database.Sql.{rows, written}
import util.database.stored.StoredCreator
import util.jobs.stored.{RunJobRow, StoredStarter}
import util.nonempty.NonEmptyVector

import com.augustnagro.magnum.{sql, Frag}

final class PostgresRunJobRepository extends RunJobs.Repository:
  private def kind: Job.Kind = Job.Kind("agent")
  private def selected: Frag =
    sql"""SELECT id::uuid, status, pipeline, target_id, params::text, dry_run, creator::text, created_at, updated_at, detail::text
          FROM jobs WHERE kind = $kind"""

  def insert(row: RunJobs.Row)(using WriteTx): Either[Problems, RunJobs.Row] =
    val starter = row.starter.map(StoredStarter.Document.of)
    counted(
      row,
      sql"""INSERT INTO jobs (id, kind, status, pipeline, target_id, params, dry_run, creator, created_at, updated_at, detail)
            VALUES (${row.id}::text, $kind, ${row.status}, ${row.pipeline}, ${row.target}, ${row.params}::jsonb,
                    ${row.dry == RunJobs.Dry.Yes}, ${StoredCreator.column(
          row.creator
        )}, ${row.created}, ${row.updated}, $starter::jsonb)
            ON CONFLICT (id) DO NOTHING""".update.written
    )

  def found(id: Id[RunJobs.Row])(using ReadTx): Either[Problems, Option[RunJobs.Row]] =
    sql"$selected AND id = $id::text".query[RunJobRow].rows.flatMap(decoded).map(_.headOption)

  def listed(using ReadTx): Either[Problems, Vector[RunJobs.Row]] =
    sql"$selected ORDER BY created_at DESC, id COLLATE \"C\" DESC".query[RunJobRow].rows.flatMap(decoded)

  def matching(status: RunJobs.Status, limit: RunJobs.Limit, pipelines: Option[Set[RunJobs.Pipeline]])(using
      ReadTx
  ): Either[Problems, Vector[RunJobs.Row]] =
    val eligible = pipelines.fold(sql"")(known => sql" AND pipeline = ANY(${known.toVector.sorted}::text[])")
    sql"$selected AND status = $status $eligible ORDER BY created_at, id COLLATE \"C\" LIMIT $limit"
      .query[RunJobRow]
      .rows
      .flatMap(decoded)

  def locked(id: Id[RunJobs.Row])(using WriteTx): Either[Problems, Option[RunJobs.Row]] =
    sql"$selected AND id = $id::text FOR UPDATE".query[RunJobRow].rows.flatMap(decoded).map(_.headOption)

  def transition(row: RunJobs.Row, expected: RunJobs.Status)(using WriteTx): Either[Problems, RunJobs.Row] =
    counted(
      row,
      sql"""UPDATE jobs SET status = ${row.status}, updated_at = ${row.updated}
            WHERE kind = $kind AND id = ${row.id}::text AND status = $expected""".update.written
    ).flatMap(kept => found(kept.id).flatMap(_.toRight(NonEmptyVector.one(RunJobs.Refused.Missing(kept.id)))))

  private def counted(row: RunJobs.Row, count: Int): Either[Problems, RunJobs.Row] =
    if count == 1 then Right(row) else Left(NonEmptyVector.one(RunJobs.Refused.Concurrent(row.id)))

  private def decoded(found: Vector[RunJobRow]): Either[Problems, Vector[RunJobs.Row]] =
    found.foldLeft[Either[Problems, Vector[RunJobs.Row]]](Right(Vector.empty)) { (prior, row) =>
      for
        kept <- prior
        decoded <- row.decoded.left.map(column =>
          NonEmptyVector.one(DatabaseProblem.Unreadable(Schema.Table("jobs"), column))
        )
      yield kept :+ decoded
    }
