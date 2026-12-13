package com.histmersion
package domain.library.data

import domain.kernel.database.WriteTx
import domain.kernel.problem.Problems
import domain.library.Citekey
import kernel.boundary.db.NewtypeDb.given
import util.database.Sql.rows

import com.augustnagro.magnum.sql

object ReindexLocks:
  def postgres: ReindexPort.Locks = new ReindexPort.Locks:
    def acquire()(using WriteTx): Either[Problems, Unit] =
      sql"""SELECT citekey FROM sources ORDER BY citekey COLLATE "C" FOR UPDATE""".query[Citekey].rows.map(_ => ())
