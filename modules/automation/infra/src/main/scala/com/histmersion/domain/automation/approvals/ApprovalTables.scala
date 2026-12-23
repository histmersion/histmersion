package com.histmersion
package domain.automation.approvals

import domain.automation.subjects.Approval
import domain.kernel.database.ReadTx
import domain.kernel.problem.Problems
import kernel.boundary.db.NewtypeDb.given
import util.database.Sql
import util.database.Sql.streamed

import com.augustnagro.magnum.sql

import scala.annotation.tailrec

final class ApprovalTables:
  def check(fetch: Sql.FetchSize)(using ReadTx): Either[Problems, ApprovalTables.Report] =
    sql"${PostgresApprovalRepository.select} ORDER BY id"
      .query[PostgresApprovalRepository.Row]
      .streamed(fetch)(rows => ApprovalTables.counted(rows.map(PostgresApprovalRepository.decoded), StoredProposals()))

object ApprovalTables:
  enum Refusal derives CanEqual:
    case Row
    case Proposal(kind: Approval.Kind)

  final case class Report(read: Long, refused: Map[Refusal, Long])

  def counted(rows: Iterator[Either[Problems, ApprovalService.Record]]^, proposals: ApprovalService.Proposals): Report =
    @tailrec def loop(read: Long, refused: Map[Refusal, Long]): Report =
      if !rows.hasNext then Report(read = read, refused = refused)
      else
        rows.next() match
          case Left(_)       => loop(read, refused.updated(Refusal.Row, refused.getOrElse(Refusal.Row, 0L) + 1))
          case Right(record) =>
            proposals.read(record) match
              case Right(_) => loop(read + 1, refused)
              case Left(_)  =>
                val reason = Refusal.Proposal(record.proposed.kind)
                loop(read, refused.updated(reason, refused.getOrElse(reason, 0L) + 1))
    loop(read = 0L, refused = Map.empty)
