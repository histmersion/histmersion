package com.histmersion
package domain.catalogue.events

import domain.catalogue.events.stored.EventRow
import domain.kernel.database.ReadTx
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import domain.kernel.time.Year
import kernel.boundary.db.NewtypeDb.given
import kernel.boundary.db.TextArrayDb.given
import kernel.boundary.db.UuidArrayDb.given
import util.data.exchange.{Bundle, Carried}
import util.database.{DatabaseProblem, Schema}
import util.database.Sql.rows
import util.database.stored.StoredCreator
import util.identity.{Origin, Record}
import util.nonempty.NonEmptyVector

import com.augustnagro.magnum.sql
import hearth.kindlings.optics.syntax.*

final class PostgresEventExchange extends EventExchange.Repository:
  def labels(uids: Set[Id[Record]])(using ReadTx): Either[Problems, Map[Id[Record], Event.Id]] =
    val selected = uids.toVector.sortWith(_.precedes(_))
    sql"SELECT uid, id FROM events WHERE uid = ANY($selected::uuid[]) ORDER BY uid"
      .query[(Id[Record], Event.Id)]
      .rows
      .map(_.toMap)
  def uid(id: Event.Id)(using ReadTx): Either[Problems, Option[Id[Record]]] =
    sql"SELECT uid FROM events WHERE id = $id ORDER BY uid".query[Id[Record]].rows.map(_.headOption)
  private type Head = (
      EventRow.Tuple,
      (Option[Event.Geometry], Vector[Event.Names], Option[Event.Catalogue], Option[Event.Wikidata]),
      (Option[Event.Central], Option[Event.PlusMinus], Option[Event.DatingMethod], Option[Event.CreatedAt]),
      ((Id[Record], Id[Origin], Bundle.Time, String), Option[Id[Record]])
  )

  def records(scope: Bundle.Scope, after: Option[Id[Record]], size: Bundle.PageSize)(using
      ReadTx
  ): Either[Problems, Vector[EventExchange.Recorded]] =
    sql"""SELECT e.id, e.label, e.kind, e.not_before, e.begin_by, e.end_from, e.not_after,
                 e.historicity, e.place_id, e.parent_id, e.description, e.citekey,
                 e.scale, NULL::text, GeometryType(e.geom), ${Event.Tier.Catalogue},
                 ST_AsGeoJSON(e.geom, 17), e.names, e.catalogue, e.wikidata,
                 e.central, e.plus_minus, e.dating_method, e.created_at::text,
                 e.uid, e.origin, e.updated_at, e.creator::text, p.uid
          FROM events e LEFT JOIN events p ON p.id = e.parent_id
          WHERE (${scope.since}::timestamptz IS NULL OR e.updated_at > ${scope.since})
            AND ($after::uuid IS NULL OR e.uid > $after::uuid)
          ORDER BY e.uid LIMIT $size""".query[Head].rows.flatMap { heads =>
      heads.foldLeft[Either[Problems, Vector[EventExchange.Recorded]]](Right(Vector.empty)) { (done, row) =>
        val id = EventRow.idOf(row._1)
        for
          found <- done
          creator <- StoredCreator
            .read(row._4._1._4)
            .toRight(NonEmptyVector.one(DatabaseProblem.Unreadable(Schema.Table("events"), Schema.Column("creator"))))
          datings <- sql"""SELECT citekey, not_before, begin_by, end_from, not_after, method, note
                           FROM event_datings WHERE event_id = $id ORDER BY citekey COLLATE "C"
                        """
            .query[
              (
                  (Event.Citekey, Option[Year], Option[Year], Option[Year]),
                  (Option[Year], Option[Event.Dating.Method], Option[Event.Dating.Note])
              )
            ]
            .rows
          edges <- sql"""SELECT g.dst_id, g.kind, g.citekey, g.note, e.uid FROM event_edges g
                         JOIN events e ON e.id = g.dst_id WHERE g.src_id = $id
                         ORDER BY e.uid, g.kind COLLATE "C"
                      """.query[((Event.Id, Event.Edge.Kind, Event.Citekey, Option[Event.Edge.Note]), Id[Record])].rows
          participants <- sql"""SELECT actor, role, citekey FROM event_participants WHERE event_id = $id
                                ORDER BY actor COLLATE "C", role COLLATE "C"
                             """.query[(Event.Participant.Actor, Event.Participant.Role, Option[Event.Citekey])].rows
        yield
          val event = EventRow
            .fromTuple(row._1)
            .event
            .modify(_.geometry)
            .setTo(row._2._1)
            .modify(_.names)
            .setTo(row._2._2)
            .modify(_.catalogue)
            .setTo(row._2._3)
            .modify(_.wikidata)
            .setTo(row._2._4)
            .modify(_.central)
            .setTo(row._3._1)
            .modify(_.plusMinus)
            .setTo(row._3._2)
            .modify(_.datingMethod)
            .setTo(row._3._3)
            .modify(_.createdAt)
            .setTo(row._3._4)
            .modify(_.creator)
            .setTo(Some(creator))
          found :+ EventExchange.Recorded(
            event,
            Carried.Mark(row._4._1._1, row._4._1._2, row._4._1._3, creator),
            row._4._2,
            datings.map { (span, more) =>
              Event.Dating(
                id,
                span._1,
                Event.TimeSpan(notBefore = span._2, beginBy = span._3, endFrom = span._4, notAfter = more._1),
                more._2,
                more._3
              )
            },
            edges.map { (edge, uid) =>
              Event.Edge(srcId = id, dstId = edge._1, kind = edge._2, citekey = edge._3, note = edge._4) -> uid
            },
            participants.map((actor, role, citekey) => Event.Participant(id, actor, role, citekey))
          )
      }
    }
