package com.histmersion
package util.identity

import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.problem.Problems
import kernel.boundary.db.NewtypeDb.given
import util.database.Sql.rows
import util.identity.stored.OriginRow

import com.augustnagro.magnum.sql

final class PostgresOriginRepository extends Origin.Repository:
  def here()(using ReadTx): Either[Problems, Option[Origin]] =
    sql"${OriginRow.selected} ORDER BY id".query[OriginRow].rows.map(_.headOption.map(_.origin))
  def label(expected: Option[Origin.Label], label: Option[Origin.Label])(using
      WriteTx
  ): Either[Problems, Option[Origin]] =
    sql"""UPDATE instance SET label = $label WHERE label IS NOT DISTINCT FROM $expected
      RETURNING id, label, created_at""".query[OriginRow].rows.map(_.headOption.map(_.origin))
