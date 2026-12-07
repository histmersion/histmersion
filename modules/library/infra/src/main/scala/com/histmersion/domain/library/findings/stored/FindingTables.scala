package com.histmersion.domain.library.findings.stored

import com.histmersion.kernel.boundary.db.TextArrayDb.given
import com.histmersion.kernel.boundary.db.NewtypeDb.given
import com.augustnagro.magnum.sql
import com.histmersion.domain.kernel.database.ReadTx
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.domain.library.findings.stored.FindingRow.Malformed
import com.histmersion.util.database.Sql
import com.histmersion.util.database.Sql.streamed
import scala.annotation.tailrec

final class FindingTables:
  def check(fetch: Sql.FetchSize)(using ReadTx): Either[Problems, FindingTables.Report] =
    sql"${FindingRow.selected} ORDER BY id"
      .query[FindingRow.Columns]
      .streamed(fetch)(rows => FindingTables.Report(findings = FindingTables.counted(rows.map(FindingRow.fromTuple))))

object FindingTables:
  final case class Count(read: Long, malformed: Map[Malformed, Long])

  final case class Report(findings: Count)

  def counted(rows: Iterator[FindingRow]^): Count =
    @tailrec def loop(read: Long, malformed: Map[Malformed, Long]): Count =
      if !rows.hasNext then Count(read = read, malformed = malformed)
      else
        rows.next().finding match
          case Right(_)     => loop(read = read + 1, malformed = malformed)
          case Left(reason) =>
            loop(read = read, malformed = malformed.updated(reason, malformed.getOrElse(reason, 0L) + 1))
    loop(read = 0L, malformed = Map.empty)
