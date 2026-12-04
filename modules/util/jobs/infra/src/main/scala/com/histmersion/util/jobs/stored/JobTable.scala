package com.histmersion.util.jobs.stored

import com.augustnagro.magnum.sql
import com.histmersion.domain.kernel.database.ReadTx
import com.histmersion.util.database.Sql
import com.histmersion.util.database.Sql.streamed
import com.histmersion.util.jobs.Job
import scala.annotation.tailrec

final class JobTable:
  def check(fetch: Sql.FetchSize)(using ReadTx): JobTable.Report =
    sql"${JobRow.selected} ORDER BY id"
      .query[JobRow]
      .streamed(fetch)(rows => JobTable.counted(rows))

object JobTable:
  final case class Refusal(kind: Job.Kind, status: String)

  final case class Report(read: Long, refused: Map[Refusal, Long])

  def counted(rows: Iterator[JobRow]^): Report =
    @tailrec def loop(read: Long, refused: Map[Refusal, Long]): Report =
      if !rows.hasNext then Report(read = read, refused = refused)
      else
        val row = rows.next()
        row.job match
          case Some(_) => loop(read + 1, refused)
          case None    =>
            val refusal = Refusal(kind = row.kind, status = row.status)
            loop(read, refused.updated(refusal, refused.getOrElse(refusal, 0L) + 1))
    loop(read = 0L, refused = Map.empty)
