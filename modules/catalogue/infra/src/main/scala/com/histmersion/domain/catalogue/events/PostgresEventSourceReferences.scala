package com.histmersion
package domain.catalogue.events

import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.problem.Problems
import kernel.boundary.db.NewtypeDb.given
import kernel.boundary.db.TextArrayDb.given
import util.database.Sql.{rows, written}

import com.augustnagro.magnum.sql

final class PostgresEventSourceReferences extends Event.SourceReferences:
  def renamed(from: Event.Citekey, to: Event.Citekey)(using
      WriteTx
  ): Either[Problems, Event.SourceReferences.Renamed] =
    Right(
      Event.SourceReferences.Renamed(
        events = Event.SourceReferences.Rows.counted(
          sql"UPDATE events SET citekey = $to WHERE citekey = $from".update.written
        ),
        datings = Event.SourceReferences.Rows.counted(
          sql"""UPDATE event_datings d SET citekey = $to WHERE d.citekey = $from
                AND NOT EXISTS (SELECT 1 FROM event_datings o WHERE o.event_id = d.event_id AND o.citekey = $to)""".update.written
        ),
        edges = Event.SourceReferences.Rows.counted(
          sql"UPDATE event_edges SET citekey = $to WHERE citekey = $from".update.written
        ),
        participants = Event.SourceReferences.Rows.counted(
          sql"UPDATE event_participants SET citekey = $to WHERE citekey = $from".update.written
        )
      )
    )

  def referring(keys: Vector[Event.Citekey])(using ReadTx): Either[Problems, Event.SourceReferences.Referring] =
    for
      events <-
        sql"SELECT id, label FROM events WHERE citekey = ANY($keys::text[]) ORDER BY id COLLATE \"C\""
          .query[(Event.Id, Event.Label)]
          .rows
      edges <-
        sql"""SELECT src_id, kind, dst_id FROM event_edges WHERE citekey = ANY($keys::text[])
              ORDER BY src_id COLLATE "C", kind COLLATE "C", dst_id COLLATE "C""""
          .query[(Event.Id, Event.Edge.Kind, Event.Id)]
          .rows
      participants <-
        sql"""SELECT event_id, actor FROM event_participants WHERE citekey = ANY($keys::text[])
              ORDER BY event_id COLLATE "C", actor COLLATE "C", role COLLATE "C""""
          .query[(Event.Id, Event.Participant.Actor)]
          .rows
      datings <-
        sql"SELECT count(*)::int FROM event_datings WHERE citekey = ANY($keys::text[])".query[Int].rows.map(_.sum)
    yield Event.SourceReferences.Referring(
      events = events.map((id, label) => Event.SourceReferences.Named(id, label)),
      edges = edges.map((src, kind, dst) => Event.SourceReferences.Linking(src = src, kind = kind, dst = dst)),
      participants = participants.map((event, actor) => Event.SourceReferences.Acting(event, actor)),
      datings = Event.SourceReferences.Rows.counted(datings)
    )

  def deleting(keys: Vector[Event.Citekey])(using WriteTx): Either[Problems, Unit] =
    val _ = sql"DELETE FROM event_datings WHERE citekey = ANY($keys::text[])".update.written
    Right(())
