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
    sql"""SELECT id::uuid, status, pipeline, target_id, params::text, dry_run, creator::text, created_at, updated_at, detail::text,
                 pipeline_version, target_kind, citekey, model, budget_usd, budget_tokens, acquire_item, goal_slug,
                 parent_job::uuid, origin, manager_id, manager_item, progress, error::text, warnings, result::text, resume_at, heartbeat_at
          FROM jobs WHERE kind = $kind"""

  def insert(row: RunJobs.Row)(using WriteTx): Either[Problems, RunJobs.Row] =
    val detail = StoredStarter.Document.detail(row.starter, row.observed.continuation)
    val spec = row.specification
    val observed = row.observed
    counted(
      row,
      sql"""INSERT INTO jobs (id, kind, status, pipeline, target_id, params, dry_run, creator, created_at, updated_at, detail,
                            pipeline_version, target_kind, citekey, model, budget_usd, budget_tokens, acquire_item, goal_slug,
                            parent_job, origin, manager_id, manager_item, progress, error, warnings, result, resume_at, heartbeat_at)
            VALUES (${row.id}::text, $kind, ${row.status}, ${row.pipeline}, ${row.target}, ${row.params}::jsonb,
                    ${row.dry == RunJobs.Dry.Yes}, ${StoredCreator.column(
          row.creator
        )}, ${row.created}, ${row.updated}, $detail::jsonb,
                    ${spec.version}, ${spec.targetKind}, ${spec.citekey}, ${spec.model}, ${spec.budgetUsd}, ${spec.budgetTokens},
                    ${spec.acquireItem}, ${spec.goal}, ${spec.parent}::text, ${spec.origin}, ${spec.manager}, ${spec.managerItem},
                    ${observed.progress}, ${observed.error}::jsonb, ${observed.warnings}::text[], ${observed.result}::jsonb,
                    ${observed.resumeAt}, ${observed.heartbeat})
            ON CONFLICT (id) DO NOTHING""".update.written
    )

  def found(id: Id[RunJobs.Row])(using ReadTx): Either[Problems, Option[RunJobs.Row]] =
    sql"$selected AND id = $id::text".query[RunJobRow].rows.flatMap(decoded).map(_.headOption)

  def listed(using ReadTx): Either[Problems, Vector[RunJobs.Row]] =
    sql"$selected ORDER BY created_at DESC, id COLLATE \"C\" DESC".query[RunJobRow].rows.flatMap(decoded)

  def recent(statuses: Set[RunJobs.Status], since: RunJobs.Stamp)(using ReadTx): Either[Problems, Vector[RunJobs.Row]] =
    sql"""$selected AND (status = ANY(${statuses.toVector.sorted}::text[]) OR created_at >= $since)
          ORDER BY created_at DESC, id COLLATE "C" DESC"""
      .query[RunJobRow]
      .rows
      .flatMap(decoded)

  def matching(status: RunJobs.Status, limit: RunJobs.Limit, pipelines: Option[Set[RunJobs.Pipeline]])(using
      ReadTx
  ): Either[Problems, Vector[RunJobs.Row]] =
    val eligible = pipelines.fold(sql"")(known => sql" AND pipeline = ANY(${known.toVector.sorted}::text[])")
    sql"$selected AND status = $status $eligible ORDER BY created_at, id COLLATE \"C\" LIMIT $limit"
      .query[RunJobRow]
      .rows
      .flatMap(decoded)

  def due(asked: RunJobs.Due)(using ReadTx): Either[Problems, RunJobs.Found] =
    sql"""$selected AND (status = ${asked.waiting} OR (status = ${asked.paused} AND resume_at <= ${asked.at}))
          AND pipeline = ANY(${asked.pipelines.toVector.sorted}::text[])
          ORDER BY created_at, id COLLATE "C""""
      .query[RunJobRow]
      .rows
      .map(partitioned)

  def every(status: RunJobs.Status)(using ReadTx): Either[Problems, RunJobs.Found] =
    sql"""$selected AND status = $status ORDER BY created_at, id COLLATE "C""""
      .query[RunJobRow]
      .rows
      .map(partitioned)

  def counted(statuses: Set[RunJobs.Status])(using ReadTx): Either[Problems, Map[RunJobs.Status, RunJobs.Count]] =
    sql"""SELECT status, count(*) FROM jobs WHERE kind = $kind AND status = ANY(${statuses.toVector.sorted}::text[])
          GROUP BY status"""
      .query[(RunJobs.Status, RunJobs.Count)]
      .rows
      .map(_.toMap)

  def latest(
      pipeline: RunJobs.Pipeline,
      target: RunJobs.Target,
      excluded: Set[RunJobs.Status],
      dry: RunJobs.Dry
  )(using ReadTx): Either[Problems, Option[RunJobs.Row]] =
    sql"""$selected AND pipeline = $pipeline AND target_id = $target AND dry_run = ${dry == RunJobs.Dry.Yes}
          AND NOT (status = ANY(${excluded.toVector.sorted}::text[]))
          ORDER BY created_at DESC, id COLLATE "C" DESC LIMIT 1"""
      .query[RunJobRow]
      .rows
      .flatMap(decoded)
      .map(_.headOption)

  def locked(id: Id[RunJobs.Row])(using WriteTx): Either[Problems, Option[RunJobs.Row]] =
    sql"$selected AND id = $id::text FOR UPDATE".query[RunJobRow].rows.flatMap(decoded).map(_.headOption)

  def transition(row: RunJobs.Row, expected: RunJobs.Status)(using WriteTx): Either[Problems, RunJobs.Row] =
    val spec = row.specification
    val observed = row.observed
    val detail = StoredStarter.Document.detail(row.starter, row.observed.continuation)
    counted(
      row,
      sql"""UPDATE jobs SET status = ${row.status}, updated_at = ${row.updated}, detail = $detail::jsonb,
                           pipeline_version = ${spec.version}, target_kind = ${spec.targetKind}, citekey = ${spec.citekey},
                           model = ${spec.model}, budget_usd = ${spec.budgetUsd}, budget_tokens = ${spec.budgetTokens},
                           acquire_item = ${spec.acquireItem}, goal_slug = ${spec.goal}, parent_job = ${spec.parent}::text,
                           origin = ${spec.origin}, manager_id = ${spec.manager}, manager_item = ${spec.managerItem},
                           progress = ${observed.progress}, error = ${observed.error}::jsonb, warnings = ${observed.warnings}::text[],
                           result = ${observed.result}::jsonb, resume_at = ${observed.resumeAt}, heartbeat_at = ${observed.heartbeat}
            WHERE kind = $kind AND id = ${row.id}::text AND status = $expected""".update.written
    ).flatMap(kept => found(kept.id).flatMap(_.toRight(NonEmptyVector.one(RunJobs.Refused.Missing(kept.id)))))

  private def counted(row: RunJobs.Row, count: Int): Either[Problems, RunJobs.Row] =
    if count == 1 then Right(row) else Left(NonEmptyVector.one(RunJobs.Refused.Concurrent(row.id)))

  private def partitioned(found: Vector[RunJobRow]): RunJobs.Found =
    val read = found.map(row => row.id -> row.decoded)
    RunJobs.Found(
      rows = read.collect { case (_, Right(row)) => row },
      unreadable = read.collect { case (id, Left(column)) =>
        NonEmptyVector
          .one(RunJobs.Refused.Unreadable(id))
          .appended(DatabaseProblem.Unreadable(Schema.Table("jobs"), column))
      }
    )

  private def decoded(found: Vector[RunJobRow]): Either[Problems, Vector[RunJobs.Row]] =
    found.foldLeft[Either[Problems, Vector[RunJobs.Row]]](Right(Vector.empty)) { (prior, row) =>
      for
        kept <- prior
        decoded <- row.decoded.left.map(column =>
          NonEmptyVector.one(DatabaseProblem.Unreadable(Schema.Table("jobs"), column))
        )
      yield kept :+ decoded
    }
