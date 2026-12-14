package com.histmersion
package domain.library.findings

import domain.kernel.database.ReadTx
import domain.kernel.problem.Problems
import domain.library.Citekey
import domain.library.findings.stored.FindingRow
import kernel.boundary.db.NewtypeDb.given
import kernel.boundary.db.TextArrayDb.given
import util.database.Sql.rows

import com.augustnagro.magnum.sql

final class PostgresFindingRepository extends Finding.Repository:
  def forIds(ids: Vector[Finding.Id])(using ReadTx): Either[Problems, Vector[Finding]] =
    sql"""${FindingRow.selected} WHERE id = ANY($ids::text[]) ORDER BY id COLLATE "C""""
      .query[FindingRow.Columns]
      .rows
      .map(_.map(FindingRow.fromTuple))
      .flatMap(found => FindingRow.decoded(found.map(_.finding)))

  def ofSource(citekey: Citekey)(using ReadTx): Either[Problems, Vector[Finding]] =
    sql"""${FindingRow.selected} WHERE citekey = $citekey ORDER BY id COLLATE "C""""
      .query[FindingRow.Columns]
      .rows
      .map(_.map(FindingRow.fromTuple))
      .flatMap(found => FindingRow.decoded(found.map(_.finding)))
