package com.histmersion
package util.log.stored

import domain.kernel.database.ReadTx
import domain.kernel.problem.Problems
import kernel.boundary.db.NewtypeDb.given
import kernel.boundary.db.TextArrayDb.given
import util.database.Sql
import util.database.Sql.streamed

import com.augustnagro.magnum.sql

import scala.annotation.tailrec

final class LogTables:
  def check(fetch: Sql.FetchSize)(using ReadTx): Either[Problems, LogTables.Report] =
    for
      events <- sql"${StoredEvent.Row.selected} ORDER BY at, id"
        .query[StoredEvent.Row.Tuple]
        .streamed(fetch)(rows => LogTables.events(rows.map(StoredEvent.Row.fromTuple)))
      writes <- sql"SELECT ${StagedRow.selected} FROM log_writes ORDER BY seq"
        .query[StagedRow.Tuple]
        .streamed(fetch)(rows => LogTables.counted(rows.map(row => StagedRow.fromTuple(row).event.isDefined)))
      counts <- sql"SELECT ${CountRow.selected} FROM log_counts ORDER BY minute, tbl, op"
        .query[CountRow.Tuple]
        .streamed(fetch)(rows => LogTables.counted(rows.map(row => CountRow.fromTuple(row).tally.isDefined)))
    yield LogTables.Report(events = events, writes = writes, counts = counts)

object LogTables:
  final case class Unread(kind: String, column: StoredEvent.Row.Column)

  final case class Events(read: Long, unreadable: Map[Unread, Long])

  final case class Rows(read: Long, unreadable: Long)

  final case class Report(events: Events, writes: Rows, counts: Rows)

  def events(rows: Iterator[StoredEvent.Row]^): Events =
    @tailrec def loop(read: Long, unreadable: Map[Unread, Long]): Events =
      if !rows.hasNext then Events(read = read, unreadable = unreadable)
      else
        val row = rows.next()
        val columns = row.unreadable
        if columns.isEmpty then loop(read = read + 1, unreadable = unreadable)
        else loop(read = read, unreadable = tallied(unreadable, columns.map(column => Unread(row.kind, column))))
    loop(read = 0L, unreadable = Map.empty)

  def counted(readable: Iterator[Boolean]^): Rows =
    @tailrec def loop(read: Long, unreadable: Long): Rows =
      if !readable.hasNext then Rows(read = read, unreadable = unreadable)
      else if readable.next() then loop(read = read + 1, unreadable = unreadable)
      else loop(read = read, unreadable = unreadable + 1)
    loop(read = 0L, unreadable = 0L)

  private def tallied(counts: Map[Unread, Long], keys: Vector[Unread]): Map[Unread, Long] =
    @tailrec def loop(rest: List[Unread], done: Map[Unread, Long]): Map[Unread, Long] = rest match
      case Nil          => done
      case key :: other => loop(other, done.updated(key, done.getOrElse(key, 0L) + 1))
    loop(keys.toList, counts)
