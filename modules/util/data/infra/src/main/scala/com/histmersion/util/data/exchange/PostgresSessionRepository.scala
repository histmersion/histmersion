package com.histmersion
package util.data.exchange

import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.problem.Problems
import kernel.boundary.db.NewtypeDb.given
import util.data.stored.exchange.{ResolutionRow, SessionRow}
import util.database.Sql.rows

import com.augustnagro.magnum.sql

final class PostgresSessionRepository extends Session.Repository:
  def find(bundle: Bundle.Digest)(using ReadTx): Either[Problems, Option[Session]] =
    sql"SELECT bundle, resolutions::text, updated_at FROM merge_sessions WHERE bundle = $bundle ORDER BY bundle COLLATE \"C\""
      .query[SessionRow.Columns]
      .rows
      .flatMap(decoded)

  def put(session: Session, expected: Option[Bundle.Time])(using WriteTx): Either[Problems, Option[Session]] =
    val json = ResolutionRow.Json.of(session.resolutions)
    val bundle = session.bundle
    val updated = session.updatedAt
    val statement = expected match
      case None =>
        sql"""INSERT INTO merge_sessions (bundle, resolutions, updated_at) VALUES ($bundle, $json::jsonb, $updated)
              ON CONFLICT (bundle) DO NOTHING RETURNING bundle, resolutions::text, updated_at"""
      case Some(previous) =>
        sql"""UPDATE merge_sessions SET resolutions = $json::jsonb, updated_at = $updated
              WHERE bundle = $bundle AND updated_at = $previous RETURNING bundle, resolutions::text, updated_at"""
    statement.query[SessionRow.Columns].rows.flatMap(decoded)

  private def decoded(rows: Vector[SessionRow.Columns]): Either[Problems, Option[Session]] = rows.headOption match
    case None      => Right(None)
    case Some(row) => SessionRow.of(row).model.map(Some(_))
