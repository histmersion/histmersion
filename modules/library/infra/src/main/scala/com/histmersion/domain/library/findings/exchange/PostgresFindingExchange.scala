package com.histmersion
package domain.library.findings.exchange

import domain.kernel.database.ReadTx
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import domain.library.findings.Finding
import domain.library.findings.stored.FindingRow
import kernel.boundary.db.NewtypeDb.given
import kernel.boundary.db.TextArrayDb.given
import kernel.boundary.db.UuidArrayDb.given
import util.data.exchange.Bundle
import util.database.Sql.rows
import util.identity.Record

import com.augustnagro.magnum.sql

final class PostgresFindingExchange extends FindingExchange.Repository:
  def labels(uids: Set[Id[Record]])(using ReadTx): Either[Problems, Map[Id[Record], Finding.Id]] =
    val selected = uids.toVector.sortWith(_.precedes(_))
    sql"SELECT uid, id FROM findings WHERE uid = ANY($selected::uuid[]) ORDER BY uid"
      .query[(Id[Record], Finding.Id)]
      .rows
      .map(_.toMap)
  def findings(scope: Bundle.Scope, after: Option[Id[Record]], size: Bundle.PageSize)(using
      ReadTx
  ): Either[Problems, Vector[Finding]] =
    sql"""${FindingRow.selected}
          WHERE (${scope.since}::timestamptz IS NULL OR updated_at > ${scope.since})
            AND ($after::uuid IS NULL OR uid > $after::uuid)
          ORDER BY uid LIMIT $size"""
      .query[FindingRow.Columns]
      .rows
      .flatMap(found => FindingRow.decoded(found.map(FindingRow.fromTuple).map(_.finding)))
