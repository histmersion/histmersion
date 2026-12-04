package com.histmersion.util.jobs.stored

import com.augustnagro.magnum.sql
import com.histmersion.domain.kernel.database.ReadTx
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.util.database.Sql
import com.histmersion.util.database.Sql.streamed
import com.histmersion.util.jobs.Job
import scala.annotation.tailrec

final class JobTable:
  def check(fetch: Sql.FetchSize)(using ReadTx): Either[Problems, JobTable.Report] =
    sql"${JobRow.selected} ORDER BY id"
      .query[JobRow]
      .streamed(fetch)(rows => JobTable.counted(rows))

object JobTable:
  final case class Refusal(kind: Job.Kind, status: String)

  final case class Report(read: Long, runs: Long, refused: Map[Refusal, Long], unreadableErrors: Map[Job.Kind, Long])

  def runs: Job.Kind = Job.Kind("agent")

  def counted(rows: Iterator[JobRow]^): Report =
    @tailrec def loop(read: Long, runRows: Long, refused: Map[Refusal, Long], errors: Map[Job.Kind, Long]): Report =
      if !rows.hasNext then Report(read = read, runs = runRows, refused = refused, unreadableErrors = errors)
      else
        val row = rows.next()
        val counted = row.errorReadable match
          case JobRow.Error.Unreadable => errors.updated(row.kind, errors.getOrElse(row.kind, 0L) + 1)
          case JobRow.Error.Absent | JobRow.Error.Entries => errors
        if row.kind == runs then loop(read = read, runRows = runRows + 1, refused = refused, errors = counted)
        else
          row.job match
            case Some(_) => loop(read = read + 1, runRows = runRows, refused = refused, errors = counted)
            case None    =>
              val refusal = Refusal(kind = row.kind, status = row.status)
              loop(
                read = read,
                runRows = runRows,
                refused = refused.updated(refusal, refused.getOrElse(refusal, 0L) + 1),
                errors = counted
              )
    loop(read = 0L, runRows = 0L, refused = Map.empty, errors = Map.empty)
