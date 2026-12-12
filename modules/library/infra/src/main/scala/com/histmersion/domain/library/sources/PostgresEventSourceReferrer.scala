package com.histmersion
package domain.library.sources

import domain.kernel.creator.Creator
import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.problem.Problems
import domain.library.Citekey
import kernel.boundary.db.NewtypeDb.given
import kernel.boundary.db.TextArrayDb.given
import util.database.Sql.{rows, written}

import com.augustnagro.magnum.sql

final class PostgresEventSourceReferrer extends Source.Referrer:
  def renamed(rename: Rename, shorts: Set[Citekey], creator: Creator)(using
      WriteTx
  ): Either[Problems, Source.Referrer.Renamed] =
    val from = rename.from
    val to = rename.to
    val columns = Vector(
      Source.Referrer.Column(
        table = Source.Referrer.Table("events.citekey"),
        rows = Rename.Count.of(sql"UPDATE events SET citekey = $to WHERE citekey = $from".update.written)
      ),
      Source.Referrer.Column(
        table = Source.Referrer.Table("event_datings.citekey"),
        rows = Rename.Count.of(
          sql"""UPDATE event_datings d SET citekey = $to WHERE d.citekey = $from
                AND NOT EXISTS (SELECT 1 FROM event_datings o WHERE o.event_id = d.event_id AND o.citekey = $to)""".update.written
        )
      ),
      Source.Referrer.Column(
        table = Source.Referrer.Table("event_edges.citekey"),
        rows = Rename.Count.of(sql"UPDATE event_edges SET citekey = $to WHERE citekey = $from".update.written)
      ),
      Source.Referrer.Column(
        table = Source.Referrer.Table("event_participants.citekey"),
        rows = Rename.Count.of(sql"UPDATE event_participants SET citekey = $to WHERE citekey = $from".update.written)
      )
    )
    Right(Source.Referrer.Renamed(columns = columns.filter(_.rows != Rename.Count.zero), texts = Vector.empty))

  def report(source: Source, keys: Vector[Citekey], shorts: Set[Citekey])(using
      ReadTx
  ): Either[Problems, Deletion.Report] =
    for
      events <-
        sql"SELECT id, label FROM events WHERE citekey = ANY($keys::text[]) ORDER BY id"
          .query[(String, String)]
          .rows
      edges <-
        sql"""SELECT src_id, kind, dst_id FROM event_edges WHERE citekey = ANY($keys::text[])
              ORDER BY src_id, kind, dst_id"""
          .query[(String, String, String)]
          .rows
      participants <-
        sql"""SELECT event_id, actor FROM event_participants WHERE citekey = ANY($keys::text[])
              ORDER BY event_id, actor, role"""
          .query[(String, String)]
          .rows
      datings <-
        sql"SELECT count(*)::int FROM event_datings WHERE citekey = ANY($keys::text[])"
          .query[Int]
          .rows
          .map(_.headOption.getOrElse(0))
    yield Deletion.Report(
      blockers = events.map((id, label) =>
        Deletion.Blocker(
          kind = Deletion.Kind.Event,
          id = Deletion.Id.lifted(id),
          title = Some(Deletion.Title.lifted(label))
        )
      ) ++ edges.map((src, kind, dst) =>
        Deletion.Blocker(
          kind = Deletion.Kind.EventEdge,
          id = Deletion.Id.lifted(s"$src $kind $dst"),
          title = None
        )
      ) ++ participants.map((event, actor) =>
        Deletion.Blocker(
          kind = Deletion.Kind.EventParticipant,
          id = Deletion.Id.lifted(event),
          title = Some(Deletion.Title.lifted(actor))
        )
      ),
      counts = Vector(Deletion.Part.EventDatings -> datings).collect {
        case (part, rows) if rows > 0 => Deletion.Count(part = part, rows = Deletion.Rows.of(rows))
      },
      coverage = Vector.empty,
      mentions = Vector.empty
    )

  def deleting(source: Source, keys: Vector[Citekey])(using WriteTx): Either[Problems, Unit] =
    val _ = sql"DELETE FROM event_datings WHERE citekey = ANY($keys::text[])".update.written
    Right(())
