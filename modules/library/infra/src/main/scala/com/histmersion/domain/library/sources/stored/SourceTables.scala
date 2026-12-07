package com.histmersion.domain.library.sources.stored

import com.histmersion.kernel.boundary.db.TextArrayDb.given
import com.histmersion.kernel.boundary.db.NewtypeDb.given
import com.augustnagro.magnum.sql
import com.histmersion.domain.kernel.database.ReadTx
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.domain.library.sources.stored.SourceRow.Malformed
import com.histmersion.util.database.Sql
import com.histmersion.util.database.Sql.streamed
import scala.annotation.tailrec

final class SourceTables:
  def check(fetch: Sql.FetchSize)(using ReadTx): Either[Problems, SourceTables.Report] =
    sql"${SourceRow.selected} ORDER BY citekey"
      .query[SourceRow.Columns]
      .streamed(fetch)(rows => SourceTables.Report(sources = SourceTables.counted(rows.map(SourceRow.fromTuple))))

object SourceTables:
  final case class Count(read: Long, malformed: Map[Malformed, Long])

  final case class Report(sources: Count)

  def counted(rows: Iterator[SourceRow]^): Count =
    @tailrec def loop(read: Long, malformed: Map[Malformed, Long]): Count =
      if !rows.hasNext then Count(read = read, malformed = malformed)
      else
        rows.next().source match
          case Right(_)     => loop(read = read + 1, malformed = malformed)
          case Left(reason) =>
            loop(read = read, malformed = malformed.updated(reason, malformed.getOrElse(reason, 0L) + 1))
    loop(read = 0L, malformed = Map.empty)
