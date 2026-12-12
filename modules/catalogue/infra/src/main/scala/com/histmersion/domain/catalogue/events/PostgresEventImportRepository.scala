package com.histmersion
package domain.catalogue.events

import domain.catalogue.events.stored.CatalogueRecordJson
import domain.catalogue.places.Place
import domain.kernel.creator.Creator
import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.problem.Problems
import domain.kernel.time.Year
import kernel.boundary.db.NewtypeDb.given
import kernel.boundary.db.TextArrayDb.given
import util.database.Sql.{rows, written}
import util.database.stored.StoredCreator

import com.augustnagro.magnum.sql

final class PostgresEventImportRepository(events: PostgresEventRepository)
    extends EventImportService.Repository:
  def storedRecords(
      provider: Option[Event.CatalogueInfo.Id]
  )(using ReadTx): Either[Problems, Vector[(Event.Id, Event.CatalogueRecord)]] =
    val where = provider.fold(sql"")(p => sql" WHERE c.provider = ${Event.CatalogueInfo.Id.rawOf(p)}")
    sql"SELECT c.event_id, c.record::text FROM event_catalogue c$where ORDER BY c.event_id, c.provider, c.provider_id"
      .query[(Event.Id, String)]
      .rows
      .map(_.flatMap { (id, raw) => CatalogueRecordJson.read(raw).map(id -> _) })

  def partsDone(provider: Event.CatalogueInfo.Id)(using
      ReadTx
  ): Either[Problems, Set[EventImportService.CataloguePart.Name]] =
    sql"SELECT part FROM event_import_parts WHERE provider = ${Event.CatalogueInfo.Id.rawOf(provider)} ORDER BY part"
      .query[String]
      .rows
      .map(_.map(EventImportService.CataloguePart.Name.lifted).toSet)

  def correctionsOf(id: Event.Id)(using ReadTx): Either[Problems, Vector[Event.Correction]] =
    events.correctionsOf(id)

  def upstreamOf(id: Event.Id)(using ReadTx): Either[Problems, Option[(Event.Correction.Upstream, String)]] =
    events.upstreamOf(id)

  def upsertImported(eventId: Event.Id, record: Event.CatalogueRecord, creator: Creator)(using
      WriteTx
  ): Either[Problems, Unit] =
    val span = EventImportService.spanOf(record)
    val geom =
      record.lat.flatMap(lat => record.lon.map(lon => s"""{"type":"Point","coordinates":[${Place.Lon.rawOf(lon)},${Place.Lat.rawOf(lat)}]}"""))
    val names = (Event.Names.lifted(Event.Label.rawOf(record.label)) +: record.names).distinct
    val provider = Event.CatalogueRecord.Provider.rawOf(record.provider)
    val providerId = Event.CatalogueRecord.ProviderId.rawOf(record.providerId)
    val _ =
      sql"""INSERT INTO events (id, label, kind, not_before, begin_by, end_from, not_after,
                              historicity, geom, description, citekey, scale, names, catalogue,
                              central, plus_minus, dating_method, creator)
          VALUES ($eventId, ${record.label}, ${record.kind},
                  ${span.notBefore}, ${span.beginBy}, ${span.endFrom}, ${span.notAfter},
                  ${record.historicity},
                  CASE WHEN $geom::text IS NULL THEN NULL ELSE ST_SetSRID(ST_GeomFromGeoJSON($geom::text), 4326) END,
                  ${record.description}, NULL, NULL, $names::text[], $provider,
                  ${record.central}, ${record.plusMinus}, ${record.datingMethod},
                  ${StoredCreator.written(creator)}::jsonb)
          ON CONFLICT (id) DO UPDATE SET
            label = EXCLUDED.label, kind = EXCLUDED.kind,
            not_before = EXCLUDED.not_before, begin_by = EXCLUDED.begin_by,
            end_from = EXCLUDED.end_from, not_after = EXCLUDED.not_after,
            historicity = EXCLUDED.historicity, geom = EXCLUDED.geom,
            description = EXCLUDED.description, names = EXCLUDED.names, catalogue = EXCLUDED.catalogue,
            central = EXCLUDED.central, plus_minus = EXCLUDED.plus_minus,
            dating_method = EXCLUDED.dating_method""".update.written
    val _ =
      sql"""INSERT INTO event_catalogue (provider, provider_id, event_id, url, label, kind,
                                        not_before, begin_by, end_from, not_after, lat, lon,
                                        vei, magnitude, deaths, historicity, record)
            VALUES ($provider, $providerId, $eventId, ${record.url}, ${record.label}, ${record.kind},
                    ${span.notBefore}, ${span.beginBy}, ${span.endFrom}, ${span.notAfter},
                    ${record.lat}, ${record.lon},
                    ${record.vei}, ${record.magnitude}, ${record.deaths}, ${record.historicity},
                    ${Event.CatalogueRecord.Raw.rawOf(record.raw)}::jsonb)
            ON CONFLICT (provider, provider_id) DO UPDATE SET
              event_id = EXCLUDED.event_id, url = EXCLUDED.url, label = EXCLUDED.label, kind = EXCLUDED.kind,
              not_before = EXCLUDED.not_before, begin_by = EXCLUDED.begin_by, end_from = EXCLUDED.end_from,
              not_after = EXCLUDED.not_after, lat = EXCLUDED.lat, lon = EXCLUDED.lon,
              vei = EXCLUDED.vei, magnitude = EXCLUDED.magnitude, deaths = EXCLUDED.deaths,
              historicity = EXCLUDED.historicity, record = EXCLUDED.record, retrieved_at = now()""".update.written
    Right(())

  def applyCorrectionValue(
      eventId: Event.Id,
      field: Event.Correction.Field,
      value: Event.Correction.Value
  )(using WriteTx): Either[Problems, Unit] =
    val raw = Event.Correction.Value.rawOf(value)
    val update = Event.Correction.Field.rawOf(field) match
      case "label"        => sql"UPDATE events SET label = $raw::jsonb #>> '{}' WHERE id = $eventId"
      case "kind"         => sql"UPDATE events SET kind = $raw::jsonb #>> '{}' WHERE id = $eventId"
      case "description"  => sql"UPDATE events SET description = $raw::jsonb #>> '{}' WHERE id = $eventId"
      case "citekey"      => sql"UPDATE events SET citekey = $raw::jsonb #>> '{}' WHERE id = $eventId"
      case "historicity"  => sql"UPDATE events SET historicity = $raw::jsonb #>> '{}' WHERE id = $eventId"
      case "placeId"      => sql"UPDATE events SET place_id = $raw::jsonb #>> '{}' WHERE id = $eventId"
      case "parentId"     => sql"UPDATE events SET parent_id = $raw::jsonb #>> '{}' WHERE id = $eventId"
      case "scale"        => sql"UPDATE events SET scale = $raw::jsonb #>> '{}' WHERE id = $eventId"
      case "wikidata"     => sql"UPDATE events SET wikidata = $raw::jsonb #>> '{}' WHERE id = $eventId"
      case "timeSpan"     =>
        import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
        import hearth.kindlings.jsoniterjson.{Json, JsonObject}
        import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
        import scala.util.Try
        val ts = Try(readFromString[Json](raw)(using jsonValueCodec)).toOption
          .flatMap(_.asObject)
          .getOrElse(JsonObject.empty)
        def year(f: String): Option[Year] =
          ts(f).flatMap(_.asNumber).map(_.toString.toLongOption).flatten.flatMap(l => Year.lift.parsed(Event.RawYear.lifted(l)).toOption)
        sql"""UPDATE events SET not_before = ${year("notBefore")}, begin_by = ${year("beginBy")},
              end_from = ${year("endFrom")}, not_after = ${year("notAfter")} WHERE id = $eventId"""
      case _              => sql"SELECT 1 WHERE false"
    val _ = update.update.written
    Right(())

  def reconcileCorrections(
      eventId: Event.Id,
      upstreamNow: Map[String, String]
  )(using WriteTx): Either[Problems, Vector[(Event.Correction.Field, Event.Correction.Outcome)]] =
    for
      rows <-
        sql"""SELECT c.id, c.field, c.value::text, c.upstream_value::text
              FROM corrections c
              WHERE c.target_kind = 'event' AND c.target_id = $eventId AND c.status = 'active'
              ORDER BY c.field, c.id"""
          .query[(Long, String, String, String)]
          .rows
      outcomes = rows.map { (id, field, value, upstreamValue) =>
        val now = upstreamNow.getOrElse(field, "null")
        val outcome = Event.Correction.reconcile(
          Event.Correction.Value.lifted(value),
          Event.Correction.UpstreamValue.lifted(upstreamValue),
          Event.Correction.UpstreamValue.lifted(now)
        )
        val status = outcome match
          case Event.Correction.Outcome.Keep     => "active"
          case Event.Correction.Outcome.Retire   => "agreed"
          case Event.Correction.Outcome.Conflict => "conflict"
        val _ =
          sql"""UPDATE corrections SET status = $status, upstream_now = $now::jsonb, checked_at = now()
                WHERE id = $id""".update.written
        (Event.Correction.Field.lifted(field), outcome)
      }
    yield outcomes

  def markPart(
      provider: Event.CatalogueInfo.Id,
      part: EventImportService.CataloguePart.Name,
      records: EventImportService.Count
  )(using WriteTx): Either[Problems, Unit] =
    val _ =
      sql"""INSERT INTO event_import_parts (provider, part, records)
            VALUES (${Event.CatalogueInfo.Id.rawOf(provider)}, ${EventImportService.CataloguePart.Name.rawOf(part)}, ${EventImportService.Count.rawOf(records)})
            ON CONFLICT (provider, part) DO NOTHING""".update.written
    Right(())

  def clearParts(provider: Event.CatalogueInfo.Id)(using WriteTx): Either[Problems, Unit] =
    val _ =
      sql"DELETE FROM event_import_parts WHERE provider = ${Event.CatalogueInfo.Id.rawOf(provider)}".update.written
    Right(())

  def updateDating(eventId: Event.Id, record: Event.CatalogueRecord)(using
      WriteTx
  ): Either[Problems, Boolean] =
    val span = EventImportService.spanOf(record)
    val spans =
      sql"SELECT not_before, begin_by, end_from, not_after FROM events WHERE id = $eventId"
        .query[(Option[Year], Option[Year], Option[Year], Option[Year])]
        .rows
        .map(_.headOption)
    val datings =
      sql"SELECT central, plus_minus, dating_method FROM events WHERE id = $eventId"
        .query[(Option[Event.Central], Option[Event.PlusMinus], Option[Event.DatingMethod])]
        .rows
        .map(_.headOption)
    val changed =
      (spans.toOption.flatten, datings.toOption.flatten) match
        case (Some((nb, bb, ef, na)), Some((c, p, m))) =>
          nb != span.notBefore || bb != span.beginBy || ef != span.endFrom || na != span.notAfter ||
          c != record.central || p != record.plusMinus || m != record.datingMethod
        case _ => false
    if changed then
      val _ =
        sql"""UPDATE events SET not_before = ${span.notBefore}, begin_by = ${span.beginBy},
              end_from = ${span.endFrom}, not_after = ${span.notAfter},
              central = ${record.central}, plus_minus = ${record.plusMinus},
              dating_method = ${record.datingMethod} WHERE id = $eventId""".update.written
    Right(changed)