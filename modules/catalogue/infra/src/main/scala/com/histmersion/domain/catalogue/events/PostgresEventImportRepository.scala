package com.histmersion
package domain.catalogue.events

import domain.catalogue.places.Place
import domain.catalogue.stored.{CatalogueRecordJson, CorrectionJson}
import domain.kernel.creator.Creator
import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.problem.Problems
import domain.kernel.time.Year
import kernel.boundary.db.NewtypeDb.given
import kernel.boundary.db.TextArrayDb.given
import util.data.exchange.Carried
import util.database.Sql.{rows, written}
import util.database.stored.StoredCreator

import com.augustnagro.magnum.sql

import scala.annotation.tailrec

final class PostgresEventImportRepository(events: PostgresEventRepository, exchange: Option[Carried.Site] = None)
    extends EventImportService.Repository:
  private val anchor =
    sql"(SELECT CASE WHEN GeometryType(g) = 'POINT' THEN g ELSE ST_PointOnSurface(g) END FROM (SELECT coalesce(e.geom, ep.geom) AS g) x)"

  def stored(using ReadTx): Either[Problems, Vector[EventMerge.Stored]] =
    for
      rows <-
        sql"""SELECT e.id, e.kind, e.not_before, e.begin_by, e.end_from, e.not_after,
                     ST_Y(a.pt), ST_X(a.pt), e.wikidata
              FROM events e LEFT JOIN places ep ON ep.id = e.place_id
              CROSS JOIN LATERAL (SELECT $anchor AS pt) a
              ORDER BY e.id COLLATE "C""""
          .query[
            (
                (Event.Id, Event.Kind, Option[Year], Option[Year]),
                (Option[Year], Option[Year]),
                (Option[Place.Lat], Option[Place.Lon], Option[Event.Wikidata])
            )
          ]
          .rows
      keys <-
        sql"""SELECT event_id, provider, provider_id FROM event_catalogue
              ORDER BY event_id COLLATE "C", provider COLLATE "C", provider_id COLLATE "C""""
          .query[(Event.Id, Event.Catalogue, Event.CatalogueRecord.ProviderId)]
          .rows
    yield
      val keysOf = keys.groupMap(_._1)((_, provider, providerId) => Event.CatalogueRecord.Key(provider, providerId))
      rows.map { case ((id, kind, notBefore, beginBy), (endFrom, notAfter), (lat, lon, wikidata)) =>
        EventMerge.Stored(
          id = id,
          kind = kind,
          timeSpan = Event.TimeSpan(notBefore = notBefore, beginBy = beginBy, endFrom = endFrom, notAfter = notAfter),
          point = lat.zip(lon).map((latitude, longitude) => Place.Point(latitude, longitude)),
          wikidata = wikidata,
          keys = keysOf.getOrElse(id, Vector.empty).toSet
        )
      }

  def target(id: Event.Id)(using ReadTx): Either[Problems, Option[EventImportService.Target]] =
    for
      catalogue <- sql"SELECT catalogue FROM events WHERE id = $id".query[Option[Event.Catalogue]].rows
      keys <-
        sql"""SELECT provider, provider_id FROM event_catalogue WHERE event_id = $id
              ORDER BY provider COLLATE "C", provider_id COLLATE "C""""
          .query[(Event.Catalogue, Event.CatalogueRecord.ProviderId)]
          .rows
    yield catalogue.headOption.map(owned =>
      EventImportService.Target(
        owned,
        keys.map((provider, providerId) => Event.CatalogueRecord.Key(provider, providerId))
      )
    )

  def correctionsOf(id: Event.Id)(using ReadTx): Either[Problems, Vector[Event.Correction]] =
    events.correctionsOf(id)

  def insert(
      id: Event.Id,
      record: Event.CatalogueRecord,
      names: Vector[Event.Names],
      wikidata: Option[Event.Wikidata],
      at: Event.CreatedAt
  )(using WriteTx, Creator): Either[Problems, Unit] =
    val creator = summon[Creator]
    val mark = exchange.map(_.fresh(creator))
    val _ =
      sql"""INSERT INTO events (id, label, kind, not_before, begin_by, end_from, not_after, historicity, geom,
                                description, wikidata, names, catalogue, central, plus_minus, dating_method, creator,
                                created_at, uid, origin, updated_at)
            VALUES ($id, ${record.label}, ${EventTaxonomy.canonical(record.kind)},
                    ${record.timeSpan.notBefore}, ${record.timeSpan.beginBy},
                    ${record.timeSpan.endFrom}, ${record.timeSpan.notAfter}, ${record.historicity},
                    CASE WHEN ${record.lat}::float8 IS NULL OR ${record.lon}::float8 IS NULL THEN NULL
                         ELSE ST_SetSRID(ST_MakePoint(${record.lon}::float8, ${record.lat}::float8), 4326) END,
                    ${record.description}, $wikidata, $names::text[], ${record.provider}, ${record.central},
                    ${record.plusMinus}, ${record.datingMethod}, ${StoredCreator.column(creator)},
                    $at::timestamptz, coalesce(${mark.map(_.uid)}::uuid, uuidv7()),
                    coalesce(${mark.map(_.origin)}::uuid, histmersion_instance_id()),
                    coalesce(${mark.map(_.updated)}::timestamptz, now()))""".update.written
    Right(())

  def refresh(
      id: Event.Id,
      refreshed: EventImportService.Refreshed,
      names: Vector[Event.Names],
      wikidata: Option[Event.Wikidata]
  )(using WriteTx): Either[Problems, Unit] =
    val geometry = refreshed.geometry
    val _ =
      sql"""UPDATE events SET label = ${refreshed.label}, kind = ${refreshed.kind},
              not_before = ${refreshed.timeSpan.notBefore}, begin_by = ${refreshed.timeSpan.beginBy},
              end_from = ${refreshed.timeSpan.endFrom}, not_after = ${refreshed.timeSpan.notAfter},
              central = ${refreshed.central}, plus_minus = ${refreshed.plusMinus},
              dating_method = ${refreshed.datingMethod}, historicity = ${refreshed.historicity},
              description = ${refreshed.description},
              geom = CASE WHEN $geometry::text IS NULL THEN NULL
                          ELSE ST_SetSRID(ST_GeomFromGeoJSON($geometry::text), 4326) END,
              wikidata = coalesce(wikidata, $wikidata),
              names = (SELECT coalesce(array_agg(DISTINCT n COLLATE "C" ORDER BY n COLLATE "C"), '{}')
                       FROM unnest(names || $names::text[]) n)
            WHERE id = $id""".update.written
    Right(())

  def fill(id: Event.Id, names: Vector[Event.Names], wikidata: Option[Event.Wikidata])(using
      WriteTx
  ): Either[Problems, Unit] =
    val _ =
      sql"""UPDATE events SET wikidata = coalesce(wikidata, $wikidata),
              names = (SELECT coalesce(array_agg(DISTINCT n COLLATE "C" ORDER BY n COLLATE "C"), '{}')
                       FROM unnest(names || $names::text[]) n)
            WHERE id = $id""".update.written
    Right(())

  def checked(corrections: Vector[Event.Correction])(using WriteTx): Either[Problems, Unit] =
    @tailrec
    def loop(rest: List[Event.Correction]): Either[Problems, Unit] =
      rest match
        case Nil                => Right(())
        case correction :: tail =>
          val now: Either[Problems, Option[String]] = correction.upstreamNow match
            case None        => Right(None)
            case Some(value) => CorrectionJson.written(value).map(Some(_))
          now match
            case Left(problems) => Left(problems)
            case Right(text)    =>
              val _ =
                sql"""UPDATE corrections SET status = ${correction.status.wire}, upstream_now = $text::jsonb,
                        checked_at = ${correction.checkedAt}::timestamptz
                      WHERE id = ${correction.id}""".update.written
              loop(tail)
    loop(corrections.toList)

  def upsert(id: Event.Id, record: Event.CatalogueRecord)(using WriteTx): Either[Problems, Unit] =
    val document = CatalogueRecordJson.written(record)
    val retrieved = events.exchangedAt
    val _ =
      sql"""INSERT INTO event_catalogue (provider, provider_id, event_id, url, label, kind, not_before, begin_by,
                                         end_from, not_after, lat, lon, vei, magnitude, deaths, historicity, record, retrieved_at)
            VALUES (${record.provider}, ${record.providerId}, $id, ${record.url}, ${record.label},
                    ${EventTaxonomy.canonical(record.kind)},
                    ${record.timeSpan.notBefore}, ${record.timeSpan.beginBy}, ${record.timeSpan.endFrom},
                    ${record.timeSpan.notAfter}, ${record.lat}, ${record.lon}, ${record.vei}, ${record.magnitude},
                    ${record.deaths}, ${record.historicity}, jsonb_strip_nulls($document::jsonb),
                    coalesce($retrieved::timestamptz, now()))
            ON CONFLICT (provider, provider_id) DO UPDATE SET
              event_id = EXCLUDED.event_id, url = EXCLUDED.url, label = EXCLUDED.label, kind = EXCLUDED.kind,
              not_before = EXCLUDED.not_before, begin_by = EXCLUDED.begin_by, end_from = EXCLUDED.end_from,
              not_after = EXCLUDED.not_after, lat = EXCLUDED.lat, lon = EXCLUDED.lon, vei = EXCLUDED.vei,
              magnitude = EXCLUDED.magnitude, deaths = EXCLUDED.deaths, historicity = EXCLUDED.historicity,
              record = EXCLUDED.record, retrieved_at = EXCLUDED.retrieved_at""".update.written
    Right(())

  def markPart(read: EventImportService.PartRead)(using WriteTx): Either[Problems, Unit] =
    val _ =
      sql"""INSERT INTO event_import_parts (provider, part, records) VALUES (${read.provider}, ${read.part},
                                                                            ${read.records})
            ON CONFLICT (provider, part) DO UPDATE SET records = EXCLUDED.records, done_at = now()""".update.written
    Right(())

  def records(provider: Option[Event.Catalogue])(using ReadTx): Either[Problems, EventImportService.Records] =
    val chosen = provider.fold(sql"TRUE")(found => sql"c.provider = $found")
    sql"""SELECT c.event_id, e.kind, c.record::text FROM event_catalogue c JOIN events e ON e.id = c.event_id
          WHERE $chosen
          ORDER BY c.provider COLLATE "C", c.provider_id COLLATE "C""""
      .query[(Event.Id, Event.Kind, String)]
      .rows
      .map { rows =>
        val decoded = rows.map((id, kind, document) =>
          CatalogueRecordJson.read(document).map(record => EventImportService.Records.Row(id, kind, record))
        )
        val read = decoded.flatten
        EventImportService.Records(read, EventImportService.Count.counted(rows.size - read.size))
      }

  def storedKinds(provider: Event.Catalogue)(using
      ReadTx
  ): Either[Problems, Map[Event.CatalogueRecord.Key, Event.Kind]] =
    sql"""SELECT provider, provider_id, kind FROM event_catalogue WHERE provider = $provider
          ORDER BY provider_id COLLATE "C""""
      .query[(Event.Catalogue, Event.CatalogueRecord.ProviderId, Event.Kind)]
      .rows
      .map(_.map((found, providerId, kind) => Event.CatalogueRecord.Key(found, providerId) -> kind).toMap)

  def partsDone(provider: Event.Catalogue)(using ReadTx): Either[Problems, Set[EventImportService.Part]] =
    sql"SELECT part FROM event_import_parts WHERE provider = $provider ORDER BY part COLLATE \"C\""
      .query[EventImportService.Part]
      .rows
      .map(_.toSet)

  def clearParts(provider: Event.Catalogue)(using WriteTx): Either[Problems, Unit] =
    val _ = sql"DELETE FROM event_import_parts WHERE provider = $provider".update.written
    Right(())
