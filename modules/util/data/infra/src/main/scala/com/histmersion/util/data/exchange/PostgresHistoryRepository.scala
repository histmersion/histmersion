package com.histmersion
package util.data.exchange

import domain.kernel.database.ReadTx
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import kernel.Newtype
import kernel.boundary.db.NewtypeDb.given
import kernel.boundary.db.UuidArrayDb.given
import util.data.stored.exchange.{HistoryRows, PlanningRows, ReportRow, ResolutionRow}
import util.database.{DatabaseProblem, Schema}
import util.database.Sql.rows
import util.nonempty.NonEmptyVector

import com.augustnagro.magnum.sql
import io.github.iltotore.iron.constraint.any.Pure

final class PostgresHistoryRepository extends History.Repository:
  private val headers =
    sql"""m.id, m.bundle_id, m.bundle_sha256, m.from_instance, m.from_label, m.applied_at, m.plan_hash, m.backup,
    (SELECT count(*)::int FROM merge_ledger l WHERE l.merge_id = m.id)"""
  private val entries = sql"foreign_uid, kind, merge_id, foreign_rev, local_uid, local_rev_after, decision, recorded_at"

  def list(limit: Bundle.PageSize)(using ReadTx): Either[Problems, Vector[History.Listing]] =
    sql"SELECT $headers FROM merges m ORDER BY m.applied_at DESC, m.id DESC LIMIT $limit"
      .query[HistoryRows.Header.Columns]
      .rows
      .map(_.map(HistoryRows.Header.of).map(_.model))

  def find(prefix: Id.Prefix)(using ReadTx): Either[Problems, Vector[History.Listing]] =
    val pattern = Pattern.of(prefix)
    sql"SELECT $headers FROM merges m WHERE m.id::text LIKE $pattern ORDER BY m.applied_at DESC, m.id DESC LIMIT 2"
      .query[HistoryRows.Header.Columns]
      .rows
      .map(_.map(HistoryRows.Header.of).map(_.model))

  def detail(
      id: Id[History.Merge]
  )(using ReadTx): Either[Problems, Option[(Report, Option[Resolution], Vector[PlanQuestions.Answer])]] =
    sql"SELECT report::text, resolutions::text FROM merges WHERE id = $id ORDER BY id"
      .query[(ReportRow.Json, Option[ResolutionRow.Json])]
      .rows
      .flatMap { found =>
        found.headOption match
          case None                       => Right(None)
          case Some((report, resolution)) =>
            for
              parsed <- ReportRow.Json.parsed(report)
              selected <- resolution match
                case None        => Right(None)
                case Some(value) =>
                  ResolutionRow.Json
                    .parsed(value)
                    .left
                    .map(_ =>
                      NonEmptyVector
                        .one(DatabaseProblem.Unreadable(Schema.Table("merges"), Schema.Column("resolutions")))
                    )
                    .map(Some(_))
              remembered <-
                sql"SELECT issue_id, decision FROM merge_decisions WHERE merge_id = $id ORDER BY issue_id COLLATE \"C\""
                  .query[PlanningRows.Decision.Columns]
                  .rows
                  .flatMap { values =>
                    values.foldLeft[Either[Problems, Vector[PlanQuestions.Answer]]](Right(Vector.empty)) {
                      (done, columns) =>
                        val row = PlanningRows.Decision.of(columns)
                        for previous <- done; choice <- row.choice
                        yield previous :+ PlanQuestions.Answer(row.issueId, choice, None)
                    }
                  }
            yield Some((parsed, selected, remembered))
      }

  def ledger(filter: History.Filter, limit: Bundle.PageSize)(using ReadTx): Either[Problems, Vector[History.Entry]] =
    val statement = filter match
      case History.Filter.Recent =>
        sql"SELECT $entries FROM merge_ledger ORDER BY recorded_at DESC, foreign_uid LIMIT $limit"
      case History.Filter.Merge(id) =>
        sql"SELECT $entries FROM merge_ledger WHERE merge_id = $id ORDER BY kind COLLATE \"C\", foreign_uid LIMIT $limit"
      case History.Filter.Uid(id, aliases) =>
        val selected = (aliases + id).toVector.sortWith(_.precedes(_))
        sql"SELECT $entries FROM merge_ledger WHERE foreign_uid = ANY($selected::uuid[]) OR local_uid = $id ORDER BY recorded_at DESC, foreign_uid LIMIT $limit"
    statement.query[HistoryRows.Entry.Columns].rows.flatMap { values =>
      values.foldLeft[Either[Problems, Vector[History.Entry]]](Right(Vector.empty)) { (done, columns) =>
        for previous <- done; row <- HistoryRows.Entry.of(columns).model yield previous :+ row
      }
    }

  private object Pattern extends Newtype[String, Pure]:
    def of(prefix: Id.Prefix): T = carry(unwrap(lift.carried(prefix)) + "%")
