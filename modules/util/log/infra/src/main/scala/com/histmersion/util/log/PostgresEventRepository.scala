package com.histmersion.util.log

import com.augustnagro.magnum.{sql, Frag}
import com.histmersion.domain.kernel.database.{ReadTx, WriteTx}
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.kernel.boundary.db.NewtypeDb.given
import com.histmersion.kernel.boundary.db.TextArrayDb.given
import com.histmersion.util.database.{DatabaseProblem, Schema}
import com.histmersion.util.database.Sql.{rows, written}
import com.histmersion.util.log.stored.{CountRow, StagedRow, StoredEvent, StoredKind}
import com.histmersion.util.nonempty.NonEmptyVector

final class PostgresEventRepository extends Event.Repository:
  def page(query: Query)(using ReadTx): Either[Problems, Vector[Event]] =
    val limit = query.limit.andOne
    sql"SELECT event::text FROM log_events WHERE TRUE ${PostgresEventRepository.conditions(query)} ORDER BY at DESC, id DESC LIMIT $limit"
      .query[String]
      .rows match
      case Left(problems)   => Left(problems)
      case Right(documents) => PostgresEventRepository.decoded(documents)

  def first(subject: Event.Subject)(using ReadTx): Either[Problems, Option[Event]] =
    val refs = Vector(subject.ref)
    sql"SELECT event::text FROM log_events WHERE subjects @> $refs::text[] ORDER BY at, id LIMIT 1"
      .query[String]
      .rows match
      case Left(problems)   => Left(problems)
      case Right(documents) => PostgresEventRepository.decoded(documents).map(_.headOption)

  def insert(events: Vector[Event])(using WriteTx): Either[Problems, Event.Count] =
    Right(Event.Count.sum(events.map(PostgresEventRepository.inserted)))

  def staged(limit: Query.Limit)(using WriteTx): Either[Problems, Vector[Event]] =
    sql"""DELETE FROM log_writes
           WHERE seq IN (SELECT seq FROM log_writes ORDER BY seq LIMIT $limit FOR UPDATE SKIP LOCKED)
       RETURNING ${StagedRow.selected}"""
      .query[StagedRow.Tuple]
      .rows match
      case Left(problems) => Left(problems)
      case Right(found)   =>
        val ordered = found.map(StagedRow.fromTuple).sortBy(_.seq)
        val events = ordered.flatMap(_.event)
        if events.size == ordered.size then Right(events)
        else PostgresEventRepository.unreadable(PostgresEventRepository.writes)

  def counted(using WriteTx): Either[Problems, Vector[Event.Tally]] =
    sql"DELETE FROM log_counts WHERE minute < date_trunc('minute', now()) RETURNING ${CountRow.selected}"
      .query[CountRow.Tuple]
      .rows match
      case Left(problems) => Left(problems)
      case Right(found)   =>
        val tallies = found.map(CountRow.fromTuple).flatMap(_.tally).sorted(using Event.Tally.ordering)
        if tallies.size == found.size then Right(tallies)
        else PostgresEventRepository.unreadable(PostgresEventRepository.counts)

  def expire(ordinary: Event.At, problems: Event.At)(using WriteTx): Either[Problems, Event.Count] =
    val deleted =
      sql"DELETE FROM log_events WHERE (NOT problem AND at < $ordinary) OR (problem AND at < $problems)".update.written
    Right(Event.Count.of(deleted.toLong))

  def shrink(largest: Retention.Bytes)(using WriteTx): Either[Problems, Event.Count] =
    sql"""SELECT pg_total_relation_size('log_events'), (SELECT count(*) FROM log_events),
                 coalesce((SELECT n_dead_tup FROM pg_stat_user_tables WHERE relname = 'log_events'), 0)"""
      .query[(Long, Long, Long)]
      .rows match
      case Left(problems) => Left(problems)
      case Right(found)   =>
        val footprint = found.headOption match
          case Some((bytes, rows, dead)) =>
            Retention.Footprint(
              bytes = Retention.Bytes.of(bytes),
              rows = Event.Count.of(rows),
              dead = Event.Count.of(dead)
            )
          case None =>
            Retention.Footprint(bytes = Retention.Bytes.of(0L), rows = Event.Count.zero, dead = Event.Count.zero)
        val excess = Retention.excess(footprint, largest)
        if !excess.positive then Right(Event.Count.zero)
        else
          val deleted =
            sql"DELETE FROM log_events WHERE id IN (SELECT id FROM log_events ORDER BY at, id LIMIT $excess)".update.written
          Right(Event.Count.of(deleted.toLong))

object PostgresEventRepository:
  private def inserted(event: Event)(using WriteTx): Event.Count =
    val problem = event.keeping match
      case Event.Keeping.Problem  => sql"TRUE"
      case Event.Keeping.Ordinary => sql"FALSE"
    val kind = StoredKind.of(event.kind).word
    val refs = event.subjects.map(_.ref)
    val document = StoredEvent.written(event)
    val added =
      sql"""INSERT INTO log_events (id, at, trace, label, kind, problem, subjects, event)
            VALUES (${event.id}, ${event.at}, ${event.trace.id}, ${event.trace.label}, $kind, $problem, $refs::text[],
                    $document::jsonb)
            ON CONFLICT (id) DO NOTHING""".update.written
    Event.Count.of(added.toLong)

  private def conditions(query: Query): Frag =
    val refs = query.subjects.map(_.ref)
    val trace = query.trace.fold(sql"")(found => sql" AND trace = $found")
    val label = query.label.fold(sql"")(found => sql" AND label = $found")
    val subjects = if refs.isEmpty then sql"" else sql" AND subjects @> $refs::text[]"
    val kind = query.kind.fold(sql"")(found => sql" AND kind = ${StoredKind.of(found).word}")
    val since = query.since.fold(sql"")(found => sql" AND at >= $found")
    val until = query.until.fold(sql"")(found => sql" AND at <= $found")
    val before = query.before.fold(sql"")(cursor => sql" AND (at, id) < (${cursor.at}, ${cursor.id})")
    sql"$trace$label$subjects$kind$since$until$before"

  private def decoded(documents: Vector[String]): Either[Problems, Vector[Event]] =
    val events = documents.flatMap(StoredEvent.read)
    if events.size == documents.size then Right(events) else unreadable(logEvents)

  private def unreadable[A](table: Schema.Table): Either[Problems, A] =
    val column = if table == logEvents then Schema.Column("event") else Schema.Column("op")
    Left(NonEmptyVector.one(DatabaseProblem.Unreadable(table = table, column = column)))

  private def logEvents: Schema.Table = Schema.Table("log_events")
  private def writes: Schema.Table = Schema.Table("log_writes")
  private def counts: Schema.Table = Schema.Table("log_counts")
