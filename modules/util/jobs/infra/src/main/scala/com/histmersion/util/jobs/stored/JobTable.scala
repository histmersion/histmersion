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

  final case class Unread(kind: Job.Kind, column: JobRow.Column)

  final case class Report(read: Long, runs: Long, refused: Map[Refusal, Long], unreadable: Map[Unread, Long])

  def runs: Job.Kind = Job.Kind("agent")

  def registeredRuns: Job.Kinds.Unstoppable = Job.Kinds.Unstoppable(runs, Job.Kinds.Name("Agent run"))

  def counted(rows: Iterator[JobRow]^): Report =
    @tailrec def loop(read: Long, runRows: Long, refused: Map[Refusal, Long], unreadable: Map[Unread, Long]): Report =
      if !rows.hasNext then Report(read = read, runs = runRows, refused = refused, unreadable = unreadable)
      else
        val row = rows.next()
        val columns = row.unreadable
        val unread = columns.foldLeft(unreadable)((counts, column) => tallied(counts, Unread(row.kind, column)))
        if row.kind == runs then loop(read = read, runRows = runRows + 1, refused = refused, unreadable = unread)
        else
          row.stage match
            case Some(_) if columns.isEmpty =>
              loop(read = read + 1, runRows = runRows, refused = refused, unreadable = unread)
            case Some(_) => loop(read = read, runRows = runRows, refused = refused, unreadable = unread)
            case None    =>
              loop(
                read = read,
                runRows = runRows,
                refused = tallied(refused, Refusal(kind = row.kind, status = row.status)),
                unreadable = unread
              )
    loop(read = 0L, runRows = 0L, refused = Map.empty, unreadable = Map.empty)

  private def tallied[K](counts: Map[K, Long], key: K): Map[K, Long] =
    counts.updated(key, counts.getOrElse(key, 0L) + 1)
