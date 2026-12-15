package com.histmersion
package util.data.exchange

import domain.kernel.database.ReadTx
import domain.kernel.problem.Problems
import kernel.boundary.db.NewtypeDb.given
import util.data.stored.exchange.PlanningRows
import util.database.Sql.rows

import com.augustnagro.magnum.sql

final class StoredPlans extends MergeHistory.Repository:
  def snapshot(using ReadTx): Either[Problems, MergeHistory.State] =
    for
      ledger <- sql"SELECT foreign_uid, foreign_rev, local_uid, local_rev_after FROM merge_ledger ORDER BY foreign_uid"
        .query[PlanningRows.Ledger.Columns]
        .rows
      decisions <- sql"SELECT issue_id, decision FROM merge_decisions ORDER BY issue_id COLLATE \"C\""
        .query[PlanningRows.Decision.Columns]
        .rows
      remembered <- decisions
        .foldLeft[Either[Problems, Map[PlanQuestions.Id, PlanQuestions.Choice]]](Right(Map.empty)) { (done, columns) =>
          val row = PlanningRows.Decision.of(columns)
          for
            found <- done
            choice <- row.choice
          yield found.updated(row.issueId, choice)
        }
    yield MergeHistory.State(
      ledger.map(PlanningRows.Ledger.of).map(row => row.foreignUid -> row.entry).toMap,
      remembered
    )
