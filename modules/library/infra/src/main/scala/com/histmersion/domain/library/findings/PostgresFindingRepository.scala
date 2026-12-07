package com.histmersion.domain.library.findings

import com.histmersion.kernel.boundary.db.TextArrayDb.given
import com.augustnagro.magnum.sql
import com.histmersion.domain.kernel.database.ReadTx
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.domain.library.Citekey
import com.histmersion.domain.library.findings.stored.FindingRow
import com.histmersion.kernel.boundary.db.NewtypeDb.given
import com.histmersion.util.database.Sql.rows

final class PostgresFindingRepository extends Finding.Repository:
  def ofSource(citekey: Citekey)(using ReadTx): Either[Problems, Vector[Finding]] =
    sql"""${FindingRow.selected} WHERE citekey = $citekey ORDER BY id COLLATE "C""""
      .query[FindingRow.Columns]
      .rows
      .map(_.map(FindingRow.fromTuple))
      .flatMap(found => FindingRow.decoded(found.map(_.finding)))
