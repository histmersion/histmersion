package com.histmersion
package domain.catalogue.exchange

import domain.catalogue.events.Event
import domain.catalogue.events.stored.EventCorrectionRow
import domain.catalogue.gazetteer.{GazetteerService, PostgresGazetteerRepository}
import domain.catalogue.places.Place
import domain.catalogue.stored.{CandidatePassageJson, CatalogueRecordJson, CorrectionJson}
import domain.kernel.creator.Creator
import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import domain.kernel.time.Year
import kernel.boundary.db.NewtypeDb.given
import kernel.boundary.db.TextArrayDb.given
import util.data.exchange.{Bundle, Entry}
import util.database.{DatabaseProblem, Schema}
import util.database.Sql.rows
import util.database.Sql.written
import util.database.stored.StoredCreator
import util.identity.Record
import util.nonempty.NonEmptyVector

import com.augustnagro.magnum.sql
import com.github.plokhotnyuk.jsoniter_scala.core.JsonReaderException

final class PostgresCatalogueAuxiliary(tolerance: GazetteerService.ToleranceKm) extends CatalogueAuxiliary:
  import CatalogueAuxiliary.*

  def imported(value: Import)(using WriteTx): Either[Problems, Unit] =
    for
      _ <- value.placeAliases.foldLeft[Either[Problems, Unit]](Right(())) { (done, alias) =>
        done.flatMap { _ =>
          val _ = sql"""INSERT INTO place_aliases (alias, place_id, created_at)
                SELECT ${alias.value.alias}, id, ${alias.createdAt} FROM places
                WHERE uid = ${alias.placeUid} AND id <> ${alias.value.alias}
                  AND NOT EXISTS (SELECT 1 FROM places WHERE id = ${alias.value.alias})
                ON CONFLICT (alias) DO NOTHING""".update.written; Right(())
        }
      }
      _ <- value.eventAliases.foldLeft[Either[Problems, Unit]](Right(())) { (done, alias) =>
        done.flatMap { _ =>
          val _ = sql"""INSERT INTO event_aliases (alias, event_id, created_at)
                SELECT ${alias.alias}, id, ${alias.createdAt} FROM events
                WHERE uid = ${alias.eventUid} AND id <> ${alias.alias}
                  AND NOT EXISTS (SELECT 1 FROM events WHERE id = ${alias.alias})
                ON CONFLICT (alias) DO NOTHING""".update.written; Right(())
        }
      }
      _ <- value.siteTypes.foldLeft[Either[Problems, Unit]](Right(())) { (done, value) =>
        done.flatMap { _ =>
          val _ = sql"""UPDATE places SET site_type = ${value.value}, site_type_checked_at = ${value.checkedAt}
                WHERE id = ${value.placeId} AND ${value.checkedAt}::timestamptz IS NOT NULL
                  AND (site_type_checked_at IS NULL OR site_type_checked_at < ${value.checkedAt})""".update.written;
          Right(())
        }
      }
      _ <- value.catalogues.foldLeft[Either[Problems, Unit]](Right(())) { (done, value) =>
        done.flatMap { _ =>
          val record = value.record
          val document = CatalogueRecordJson.written(record)
          {
            val _ = sql"""INSERT INTO event_catalogue (provider, provider_id, event_id, url, label, kind, not_before,
                    begin_by, end_from, not_after, lat, lon, vei, magnitude, deaths, historicity, record, retrieved_at)
                SELECT ${record.provider}, ${record.providerId}, id, ${record.url}, ${record.label}, ${record.kind},
                  ${record.timeSpan.notBefore}, ${record.timeSpan.beginBy}, ${record.timeSpan.endFrom},
                  ${record.timeSpan.notAfter}, ${record.lat}, ${record.lon}, ${record.vei}, ${record.magnitude},
                  ${record.deaths}, ${record.historicity}, jsonb_strip_nulls($document::jsonb), ${value.retrievedAt}
                FROM events WHERE uid = ${value.eventUid}
                ON CONFLICT (provider, provider_id) DO UPDATE SET event_id = EXCLUDED.event_id, url = EXCLUDED.url,
                  label = EXCLUDED.label, kind = EXCLUDED.kind, not_before = EXCLUDED.not_before,
                  begin_by = EXCLUDED.begin_by, end_from = EXCLUDED.end_from, not_after = EXCLUDED.not_after,
                  lat = EXCLUDED.lat, lon = EXCLUDED.lon, vei = EXCLUDED.vei, magnitude = EXCLUDED.magnitude,
                  deaths = EXCLUDED.deaths, historicity = EXCLUDED.historicity, record = EXCLUDED.record,
                  retrieved_at = EXCLUDED.retrieved_at WHERE event_catalogue.retrieved_at < EXCLUDED.retrieved_at""".update.written;
            Right(())
          }
        }
      }
      _ <- value.corrections.foldLeft[Either[Problems, Unit]](Right(())) { (done, value) =>
        done.flatMap { _ =>
          val correction = value.value
          for
            document <- CorrectionJson.written(correction.value)
            upstream <- CorrectionJson.written(correction.upstreamValue)
            now <- correction.upstreamNow.fold[Either[Problems, Option[String]]](Right(None))(value =>
              CorrectionJson.written(value).map(Some(_))
            )
            creator = StoredCreator.column(Creator.unrecorded)
            _ <- {
              val _ = sql"""INSERT INTO corrections (target_kind, target_id, field, value, upstream, upstream_value,
                          upstream_now, status, created_at, updated_at, checked_at, creator)
                       VALUES (${correction.targetKind}, ${correction.targetId}, ${correction.field.wire},
                         $document::jsonb, ${correction.upstream}, $upstream::jsonb, $now::jsonb,
                         ${correction.status.wire}, ${correction.createdAt}::timestamptz, ${value.updatedAt},
                         ${correction.checkedAt}::timestamptz, $creator)
                       ON CONFLICT (target_kind, target_id, field) DO UPDATE SET value = EXCLUDED.value,
                         upstream = EXCLUDED.upstream, upstream_value = EXCLUDED.upstream_value,
                         upstream_now = EXCLUDED.upstream_now, status = EXCLUDED.status, created_at = EXCLUDED.created_at,
                         updated_at = EXCLUDED.updated_at, checked_at = EXCLUDED.checked_at
                       WHERE greatest(corrections.updated_at, corrections.checked_at) <
                         greatest(EXCLUDED.updated_at, EXCLUDED.checked_at)""".update.written; Right(())
            }
          yield ()
        }
      }
      _ <- value.candidates.foldLeft[Either[Problems, Unit]](Right(())) { (done, value) =>
        done.flatMap { _ =>
          val candidate = value.value
          val passages = CandidatePassageJson.written(candidate.passages)
          val creator = StoredCreator.column(Creator.unrecorded)
          val confirmed = Event.Candidate.Status.Confirmed.wire
          val rejected = Event.Candidate.Status.Rejected.wire
          val proposed = Event.Candidate.Status.Proposed.wire
          {
            val _ = sql"""INSERT INTO event_link_candidates (event_id, citekey, score, status, findings, passages,
                    reasons, computed_at, creator)
                SELECT id, ${candidate.citekey}, ${candidate.score}, ${candidate.status.wire},
                  ${candidate.findings}::text[], $passages::jsonb, ${candidate.reasons}::text[],
                  ${value.computedAt}, $creator FROM events WHERE uid = ${value.eventUid}
                ON CONFLICT (event_id, citekey) DO UPDATE SET
                  status = CASE WHEN event_link_candidates.status = $confirmed OR EXCLUDED.status = $confirmed THEN $confirmed
                    WHEN event_link_candidates.status = $rejected OR EXCLUDED.status = $rejected THEN $rejected ELSE $proposed END,
                  score = CASE WHEN event_link_candidates.computed_at < EXCLUDED.computed_at THEN EXCLUDED.score ELSE event_link_candidates.score END,
                  findings = CASE WHEN event_link_candidates.computed_at < EXCLUDED.computed_at THEN EXCLUDED.findings ELSE event_link_candidates.findings END,
                  passages = CASE WHEN event_link_candidates.computed_at < EXCLUDED.computed_at THEN EXCLUDED.passages ELSE event_link_candidates.passages END,
                  reasons = CASE WHEN event_link_candidates.computed_at < EXCLUDED.computed_at THEN EXCLUDED.reasons ELSE event_link_candidates.reasons END,
                  computed_at = greatest(event_link_candidates.computed_at, EXCLUDED.computed_at)""".update.written;
            Right(())
          }
        }
      }
      _ <- value.checks.foldLeft[Either[Problems, Unit]](Right(())) { (done, value) =>
        done.flatMap { _ =>
          val _ = sql"""INSERT INTO event_link_checks (event_id, checked_at)
                SELECT id, ${value.checkedAt} FROM events WHERE uid = ${value.eventUid}
                ON CONFLICT (event_id) DO UPDATE SET checked_at = EXCLUDED.checked_at
                WHERE event_link_checks.checked_at < EXCLUDED.checked_at""".update.written; Right(())
        }
      }
      applied <- value.overrides.foldLeft[Either[Problems, Vector[Place.Id]]](Right(Vector.empty)) { (done, value) =>
        done.map { found =>
          val over = value.value
          val id = over.placeId
          val stated = over.period.isDefined
          val count = sql"""INSERT INTO place_overrides (place_id, kind, period, reason, source_kind, source_period,
                  source_start_unknown, point, source_geom, creator, created_at, updated_at)
                SELECT id, ${over.kind}::text,
                  CASE WHEN $stated THEN int8range(${over.period.flatMap(_.start)}::bigint,
                    ${over.period.flatMap(_.end)}::bigint, '[]') END,
                  ${over.reason}::text, ${over.sourceKind},
                  int8range(${over.sourcePeriod.start}::bigint, ${over.sourcePeriod.end}::bigint, '[]'),
                  ${over.sourceStartUnknown}, ST_SetSRID(ST_GeomFromGeoJSON(${over.point}::text), 4326),
                  ST_SetSRID(ST_GeomFromGeoJSON(${over.sourceGeom}::text), 4326),
                  ${StoredCreator.column(value.creator)}, ${value.createdAt}, ${value.updatedAt}
                FROM places WHERE id = $id
                ON CONFLICT (place_id) DO UPDATE SET kind = EXCLUDED.kind, period = EXCLUDED.period,
                  reason = EXCLUDED.reason, point = EXCLUDED.point,
                  source_geom = CASE WHEN place_overrides.point IS NULL THEN EXCLUDED.source_geom
                                     ELSE place_overrides.source_geom END,
                  updated_at = EXCLUDED.updated_at
                WHERE place_overrides.updated_at < EXCLUDED.updated_at""".update.written
          val _ = sql"""UPDATE places SET kind = kind, period = period, start_unknown = start_unknown, geom = geom
                WHERE id = $id AND EXISTS (SELECT 1 FROM place_overrides WHERE place_id = $id)""".update.written
          if count == 0 then found else found :+ id
        }
      }
      _ <- PostgresGazetteerRepository().materialisePlaces(applied.distinct, tolerance)
      _ <- value.removals.foldLeft[Either[Problems, Unit]](Right(())) { (done, value) =>
        done.map { _ =>
          val _ = sql"""INSERT INTO place_removals (id, label, reason, removed_at)
                SELECT ${value.placeId}, ${value.label}, ${value.reason}::text, ${value.removedAt}
                WHERE NOT EXISTS (SELECT 1 FROM places WHERE id = ${value.placeId})
                ON CONFLICT (id) DO UPDATE SET label = EXCLUDED.label, reason = EXCLUDED.reason,
                  removed_at = EXCLUDED.removed_at
                WHERE place_removals.removed_at < EXCLUDED.removed_at""".update.written
        }
      }
      _ <- value.gazetteerAliases.foldLeft[Either[Problems, Unit]](Right(())) { (done, alias) =>
        done.map { _ =>
          val _ = sql"""INSERT INTO place_aliases (alias, place_id, created_at)
                SELECT ${alias.value.alias}, id, ${alias.createdAt} FROM places
                WHERE id = ${alias.value.placeId} AND id <> ${alias.value.alias}
                  AND NOT EXISTS (SELECT 1 FROM places WHERE id = ${alias.value.alias})
                ON CONFLICT (alias) DO NOTHING""".update.written
        }
      }
    yield ()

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

  private type OverrideRow = (
      (Place.Id, Option[Place.Kind], Boolean, Option[Year]),
      (Option[Year], Option[Place.Override.Reason], Place.Kind, Option[Year]),
      (Option[Year], Place.Override.SourceStartUnknown, Option[Place.Geometry], Option[Place.Geometry]),
      (String, Bundle.Time, Bundle.Time)
  )

  def overrides(scope: Bundle.Scope)(using ReadTx): Either[Problems, Vector[Overridden]] =
    sql"""SELECT place_id, kind, period IS NOT NULL, lower(period), upper(period) - 1, reason, source_kind,
            lower(source_period), upper(source_period) - 1, source_start_unknown, ST_AsGeoJSON(point, 17),
            ST_AsGeoJSON(source_geom, 17), creator::text, created_at, updated_at
          FROM place_overrides WHERE (${scope.since}::timestamptz IS NULL OR updated_at > ${scope.since})
          ORDER BY place_id COLLATE "C"""".query[OverrideRow].rows.flatMap { rows =>
      traverse(rows) { row =>
        val ((id, kind, stated, start), (end, reason, sourceKind, sourceStart), sourced, last) = row
        val (sourceEnd, unknown, point, sourceGeom) = sourced
        val (creator, created, updated) = last
        StoredCreator
          .read(creator)
          .toRight(
            NonEmptyVector.one(DatabaseProblem.Unreadable(Schema.Table("place_overrides"), Schema.Column("creator")))
          )
          .map(by =>
            Overridden(
              Place.Override(
                placeId = id,
                kind = kind,
                period = Option.when(stated)(Place.Period(start = start, end = end)),
                reason = reason,
                sourceKind = sourceKind,
                sourcePeriod = Place.Period(start = sourceStart, end = sourceEnd),
                sourceStartUnknown = unknown,
                point = point,
                sourceGeom = sourceGeom
              ),
              by,
              createdAt = created,
              updatedAt = updated
            )
          )
      }
    }

  def removals(scope: Bundle.Scope)(using ReadTx): Either[Problems, Vector[Removal]] =
    sql"""SELECT id, label, reason, removed_at FROM place_removals
          WHERE (${scope.since}::timestamptz IS NULL OR removed_at > ${scope.since}) ORDER BY id COLLATE "C""""
      .query[(Place.Id, Place.Label, Option[Place.Override.Reason], Bundle.Time)]
      .rows
      .map(_.map((id, label, reason, at) => Removal(id, label, reason, at)))

  def gazetteerAliases(scope: Bundle.Scope)(using ReadTx): Either[Problems, Vector[GazetteerAlias]] =
    sql"""SELECT a.alias, a.place_id, a.created_at FROM place_aliases a JOIN places p ON p.id = a.place_id
          WHERE p.dataset IS DISTINCT FROM 'local'
            AND (${scope.since}::timestamptz IS NULL OR a.created_at > ${scope.since})
          ORDER BY a.alias COLLATE "C""""
      .query[(Place.Alias.Alias, Place.Id, Bundle.Time)]
      .rows
      .map(_.map((alias, id, at) => GazetteerAlias(Place.Alias(alias, id), at)))

  private def traverse[A, B](values: Vector[A])(read: A => Either[Problems, B]): Either[Problems, Vector[B]] =
    val found = values.map(read)
    NonEmptyVector.from(found.flatMap(_.left.toOption.toVector.flatMap(_.toVector))).toLeft(found.flatMap(_.toOption))

  private def unreadable(column: Schema.Column): Problems =
    NonEmptyVector.one(DatabaseProblem.Unreadable(Schema.Table("event_link_candidates"), column))

  private def invalid(entry: Entry.Name): Problems =
    NonEmptyVector.one(Bundle.Refused.InvalidRecord(entry, Bundle.File.Lines(1)))
