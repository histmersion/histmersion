package com.histmersion
package domain.catalogue.exchange

import domain.catalogue.events.Event
import domain.catalogue.events.stored.EventCorrectionRow
import domain.catalogue.places.Place
import domain.catalogue.stored.{CandidatePassageJson, CatalogueRecordJson}
import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import kernel.boundary.db.NewtypeDb.given
import kernel.boundary.db.TextArrayDb.given
import util.data.exchange.{Bundle, Entry}
import util.database.{DatabaseProblem, Schema}
import util.database.Sql.rows
import util.database.Sql.written
import util.identity.Record
import util.nonempty.NonEmptyVector

import com.augustnagro.magnum.sql
import com.github.plokhotnyuk.jsoniter_scala.core.JsonReaderException

final class PostgresCatalogueAuxiliary extends CatalogueAuxiliary:
  import CatalogueAuxiliary.*

  def setSiteTypes(values: Vector[SiteType], at: Bundle.Time)(using WriteTx): Either[Problems, Unit] =
    values.foreach { value =>
      val _ =
        sql"""UPDATE places SET site_type = ${value.value}, site_type_checked_at = ${value.checkedAt}, updated_at = $at
                    WHERE id = ${value.placeId}""".update.written
      val _ =
        sql"UPDATE places SET updated_at = $at WHERE id = ${value.placeId} AND updated_at IS DISTINCT FROM $at".update.written
    }
    Right(())

  def placeAliases(scope: Bundle.Scope)(using ReadTx): Either[Problems, Vector[PlaceAlias]] =
    sql"""SELECT a.alias, a.place_id, p.uid, a.created_at FROM place_aliases a JOIN places p ON p.id = a.place_id
          WHERE p.dataset = 'local' AND (${scope.since}::timestamptz IS NULL OR a.created_at > ${scope.since})
          ORDER BY a.alias COLLATE "C"
       """
      .query[(Place.Alias.Alias, Place.Id, Id[Record], Bundle.Time)]
      .rows
      .map(_.map((alias, id, uid, at) => PlaceAlias(Place.Alias(alias, id), uid, at)))

  def eventAliases(scope: Bundle.Scope)(using ReadTx): Either[Problems, Vector[EventAlias]] =
    sql"""SELECT a.alias, e.uid, a.created_at FROM event_aliases a JOIN events e ON e.id = a.event_id
          WHERE (${scope.since}::timestamptz IS NULL OR a.created_at > ${scope.since})
          ORDER BY a.alias COLLATE "C"
       """.query[(Event.Id, Id[Record], Bundle.Time)].rows.map(_.map((alias, uid, at) => EventAlias(alias, uid, at)))

  def siteTypes(scope: Bundle.Scope)(using ReadTx): Either[Problems, Vector[SiteType]] =
    sql"""SELECT id, site_type, site_type_checked_at FROM places
          WHERE (site_type IS NOT NULL OR site_type_checked_at IS NOT NULL)
            AND (${scope.since}::timestamptz IS NULL OR site_type_checked_at > ${scope.since})
          ORDER BY id COLLATE "C"
       """
      .query[(Place.Id, Option[Place.Entry.SiteType], Option[Bundle.Time])]
      .rows
      .map(_.map((id, kind, at) => SiteType(id, kind, at)))

  def catalogues(scope: Bundle.Scope)(using ReadTx): Either[Problems, Vector[Catalogue]] =
    sql"""SELECT e.uid, c.record::text, c.retrieved_at FROM event_catalogue c JOIN events e ON e.id = c.event_id
          WHERE (${scope.since}::timestamptz IS NULL OR c.retrieved_at > ${scope.since})
          ORDER BY e.uid, c.provider COLLATE "C", c.provider_id COLLATE "C"
       """.query[(Id[Record], String, Bundle.Time)].rows.flatMap { rows =>
      traverse(rows) { (uid, document, at) =>
        CatalogueRecordJson
          .read(document)
          .map(record => Catalogue(uid, record, at))
          .toRight(invalid(Entry.Name("entities/event-catalogue.ndjson")))
      }
    }

  def corrections(scope: Bundle.Scope)(using ReadTx): Either[Problems, Vector[Corrected]] =
    sql"""SELECT c.id, c.target_kind, c.target_id, c.field, c.value::text, c.upstream_value::text,
                 c.status, c.upstream, c.upstream_now::text,
                 to_char(c.created_at AT TIME ZONE 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS.US"Z"'),
                 to_char(c.checked_at AT TIME ZONE 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS.US"Z"'), NULL::text,
                 e.uid, c.updated_at
          FROM corrections c LEFT JOIN events e ON c.target_kind = 'event' AND e.id = c.target_id
          WHERE (${scope.since}::timestamptz IS NULL OR greatest(c.updated_at, c.checked_at) > ${scope.since})
          ORDER BY c.target_kind COLLATE "C", c.target_id COLLATE "C", c.field COLLATE "C"
       """.query[(EventCorrectionRow.Tuple, Option[Id[Record]], Bundle.Time)].rows.flatMap { rows =>
      traverse(rows)((row, uid, at) => EventCorrectionRow.fromTuple(row).correction.map(Corrected(_, uid, at)))
    }

  def candidates(scope: Bundle.Scope)(using ReadTx): Either[Problems, Vector[Candidate]] =
    sql"""SELECT c.event_id, c.citekey, c.score, c.status, c.findings, c.passages::text, c.reasons, e.uid, c.computed_at
          FROM event_link_candidates c JOIN events e ON e.id = c.event_id
          WHERE (${scope.since}::timestamptz IS NULL OR c.status <> ${Event.Candidate.Status.Proposed.wire}
                 OR c.computed_at > ${scope.since}) ORDER BY e.uid, c.citekey COLLATE "C"
       """
      .query[
        (
            (Event.Id, Event.Citekey, Event.Candidate.Score, Event.Candidate.Status.Wire),
            (Vector[Event.Candidate.Finding], String, Vector[Event.Candidate.Reason]),
            (Id[Record], Bundle.Time)
        )
      ]
      .rows
      .flatMap { rows =>
        traverse(rows) {
          (
              head: (Event.Id, Event.Citekey, Event.Candidate.Score, Event.Candidate.Status.Wire),
              detail: (Vector[Event.Candidate.Finding], String, Vector[Event.Candidate.Reason]),
              mark: (Id[Record], Bundle.Time)
          ) =>
            for
              status <- Event.Candidate.Status.parse(head._4).toRight(unreadable(Schema.Column("status")))
              passages <-
                try Right(CandidatePassageJson.read(detail._2))
                catch case _: JsonReaderException => Left(unreadable(Schema.Column("passages")))
            yield Candidate(
              mark._1,
              Event.Candidate(head._1, head._2, head._3, status, detail._1, passages, detail._3, None),
              mark._2
            )
        }
      }

  def checks(scope: Bundle.Scope)(using ReadTx): Either[Problems, Vector[Check]] =
    sql"""SELECT e.uid, c.checked_at FROM event_link_checks c JOIN events e ON e.id = c.event_id
          WHERE (${scope.since}::timestamptz IS NULL OR c.checked_at > ${scope.since}) ORDER BY e.uid"""
      .query[(Id[Record], Bundle.Time)]
      .rows
      .map(_.map((uid, at) => Check(uid, at)))

  private def traverse[A, B](values: Vector[A])(read: A => Either[Problems, B]): Either[Problems, Vector[B]] =
    val found = values.map(read)
    NonEmptyVector.from(found.flatMap(_.left.toOption.toVector.flatMap(_.toVector))).toLeft(found.flatMap(_.toOption))

  private def unreadable(column: Schema.Column): Problems =
    NonEmptyVector.one(DatabaseProblem.Unreadable(Schema.Table("event_link_candidates"), column))

  private def invalid(entry: Entry.Name): Problems =
    NonEmptyVector.one(Bundle.Refused.InvalidRecord(entry, Bundle.File.Lines(1)))
