package com.histmersion
package domain.catalogue.events

import domain.catalogue.events.stored.{AssetLinkTarget, EventRow}
import domain.catalogue.evidence.Attestation
import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import domain.kernel.time.Year
import kernel.boundary.db.NewtypeDb.given
import kernel.boundary.db.TextArrayDb.given
import kernel.boundary.db.UuidArrayDb.given
import util.data.exchange.{Bundle, Carried}
import util.database.{DatabaseProblem, Schema}
import util.database.Sql.{rows, written}
import util.database.stored.StoredCreator
import util.identity.{Origin, Record}
import util.nonempty.NonEmptyVector

import com.augustnagro.magnum.sql
import hearth.kindlings.optics.syntax.*

final class PostgresEventExchange extends EventExchange.Repository:
  def removed(uid: Id[Record])(using WriteTx): Either[Problems, Unit] =
    val _ = sql"DELETE FROM events WHERE uid = $uid".update.written
    Right(())

  private def followed(from: Event.Id, to: Event.Id)(using WriteTx): Unit =
    val _ = sql"DELETE FROM event_aliases WHERE alias = $to".update.written
    val _ = sql"UPDATE events SET id = $to WHERE id = $from".update.written
    val _ =
      sql"""UPDATE attestations SET target_id = $to
            WHERE target_type = ${Attestation.TargetType.Event.wire} AND target_id = $from""".update.written
    val _ =
      sql"""UPDATE asset_links SET target_id = $to
            WHERE target_type = ${AssetLinkTarget.Event.wire} AND target_id = $from""".update.written
    val _ =
      sql"""INSERT INTO event_aliases (alias, event_id) VALUES ($from, $to)
            ON CONFLICT (alias) DO UPDATE SET event_id = EXCLUDED.event_id""".update.written

  def imported(values: Vector[EventExchange.Recorded], at: Bundle.Time)(using WriteTx): Either[Problems, Unit] =
    values
      .foldLeft[Either[Problems, Unit]](Right(())) { (done, value) =>
        for
          _ <- done
          stored <- sql"SELECT id FROM events WHERE uid = ${value.mark.uid}".query[Event.Id].rows
        yield stored.filter(_ != value.event.id).foreach(from => followed(from = from, to = value.event.id))
      }
      .flatMap(_ =>
        values.foldLeft[Either[Problems, Unit]](Right(())) { (done, value) =>
          done.flatMap { _ =>
            val event = value.event
            val creator = StoredCreator.carried(value.mark.creator)
            val scale = Option.when(event.scaleStated == Event.ScaleStated.Stated)(event.scale)
            {
              val _ = sql"""INSERT INTO events (uid, origin, id, label, kind, not_before, begin_by, end_from, not_after,
                    historicity, geom, place_id, description, citekey, updated_at, scale, catalogue, names,
                    wikidata, central, plus_minus, dating_method, creator, created_at)
              VALUES (${value.mark.uid}, ${value.mark.origin}, ${event.id}, ${event.label}, ${event.kind},
                ${event.timeSpan.notBefore}, ${event.timeSpan.beginBy}, ${event.timeSpan.endFrom},
                ${event.timeSpan.notAfter}, ${event.historicity},
                ST_SetSRID(ST_GeomFromGeoJSON(${event.geometry}), 4326), ${event.placeId}, ${event.description},
                ${event.citekey}, ${value.mark.updated}, $scale, ${event.catalogue}, ${event.names}::text[],
                ${event.wikidata}, ${event.central}, ${event.plusMinus}, ${event.datingMethod}, $creator, $at)
              ON CONFLICT (uid) DO UPDATE SET origin = EXCLUDED.origin, label = EXCLUDED.label,
                kind = EXCLUDED.kind, not_before = EXCLUDED.not_before, begin_by = EXCLUDED.begin_by,
                end_from = EXCLUDED.end_from, not_after = EXCLUDED.not_after, historicity = EXCLUDED.historicity,
                geom = EXCLUDED.geom, place_id = EXCLUDED.place_id, description = EXCLUDED.description,
                citekey = EXCLUDED.citekey, updated_at = EXCLUDED.updated_at, scale = EXCLUDED.scale,
                catalogue = EXCLUDED.catalogue, names = EXCLUDED.names, wikidata = EXCLUDED.wikidata,
                central = EXCLUDED.central, plus_minus = EXCLUDED.plus_minus,
                dating_method = EXCLUDED.dating_method""".update.written; Right(())
            }
          }
        }
      )
      .flatMap { _ =>
        values.foldLeft[Either[Problems, Unit]](Right(())) { (done, value) =>
          done.flatMap { _ =>
            val id = value.event.id
            for
              _ <- {
                val _ = sql"""UPDATE events SET parent_id = (SELECT id FROM events WHERE uid = ${value.parentUid}),
                          updated_at = ${value.mark.updated} WHERE uid = ${value.mark.uid}""".update.written; Right(())
              }
              _ <- { val _ = sql"DELETE FROM event_datings WHERE event_id = $id".update.written; Right(()) }
              _ <- { val _ = sql"DELETE FROM event_edges WHERE src_id = $id".update.written; Right(()) }
              _ <- { val _ = sql"DELETE FROM event_participants WHERE event_id = $id".update.written; Right(()) }
              _ <- value.datings.foldLeft[Either[Problems, Unit]](Right(())) { (done, dating) =>
                done.flatMap { _ =>
                  val _ =
                    sql"""INSERT INTO event_datings (event_id, citekey, not_before, begin_by, end_from, not_after, method, note)
                      VALUES ($id, ${dating.citekey}, ${dating.timeSpan.notBefore}, ${dating.timeSpan.beginBy},
                        ${dating.timeSpan.endFrom}, ${dating.timeSpan.notAfter}, ${dating.method}, ${dating.note})
                      ON CONFLICT DO NOTHING""".update.written;
                  Right(())
                }
              }
              _ <- value.edges.foldLeft[Either[Problems, Unit]](Right(())) { (done, found) =>
                done.flatMap { _ =>
                  val _ = sql"""INSERT INTO event_edges (src_id, dst_id, kind, citekey, note)
                      SELECT $id, id, ${found._1.kind}, ${found._1.citekey}, ${found._1.note}
                      FROM events WHERE uid = ${found._2} ON CONFLICT DO NOTHING""".update.written; Right(())
                }
              }
              _ <- value.participants.foldLeft[Either[Problems, Unit]](Right(())) { (done, participant) =>
                done.flatMap { _ =>
                  val _ = sql"""INSERT INTO event_participants (event_id, actor, role, citekey)
                      VALUES ($id, ${participant.actor}, ${participant.role}, ${participant.citekey})
                      ON CONFLICT DO NOTHING""".update.written; Right(())
                }
              }
            yield ()
          }
        }
      }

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
