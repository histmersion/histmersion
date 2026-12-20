package com.histmersion
package domain.automation.models

import domain.automation.stored.SpendRow
import domain.kernel.database.ReadTx
import domain.kernel.problem.Problems
import kernel.boundary.db.NewtypeDb.given
import util.database.Sql.rows

import com.augustnagro.magnum.sql

final class PostgresSpendHistory extends Spending.History:
  def since(at: Spend.At)(using ReadTx): Either[Problems, Vector[Spending.Step]] =
    sql"""SELECT model, finished_at, cost_usd, tokens_in, tokens_out, tokens_cache_read, tokens_cache_write
          FROM agent_steps
          WHERE kind = 'llm' AND model IS NOT NULL AND finished_at >= $at
          ORDER BY finished_at, job_id COLLATE "C", seq, attempt"""
      .query[SpendRow.Tuple]
      .rows
      .map(_.map(read => SpendRow.of(read).step))
