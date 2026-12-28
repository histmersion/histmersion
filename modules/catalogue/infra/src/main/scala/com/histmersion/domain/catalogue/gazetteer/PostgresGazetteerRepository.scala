package com.histmersion
package domain.catalogue.gazetteer

import domain.catalogue.places.{FindingPlaces, Place}
import domain.kernel.creator.Creator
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
import util.identity.{Record, Reference}
import util.nonempty.NonEmptyVector

import com.augustnagro.magnum.{sql, DbCodec, Frag}
import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec

import scala.annotation.tailrec

final class PostgresGazetteerRepository(exchange: Option[Carried.Site] = None)
    extends GazetteerService.Repository,
      FindingPlaces.Repository:
  private def stamped()(using WriteTx): Unit = exchange.foreach { site =>
    val at = Bundle.Time.now(site.clock)
    val _ = sql"""UPDATE places SET updated_at = $at
                  WHERE updated_at = now() AND updated_at IS DISTINCT FROM $at""".update.written
  }

  private def count(n: Int): Gazetteer.Count = Gazetteer.Count.lifted(n.toLong)

  private def periodSql(lo: Option[Year], hi: Option[Year]): Frag =
    sql"int8range($lo::bigint, CASE WHEN $hi::bigint IS NULL THEN NULL ELSE $hi::bigint + 1 END, '[)')"

  private def range(lo: Frag, hi: Frag): Frag =
    sql"int8range($lo, CASE WHEN $hi IS NULL THEN NULL ELSE $hi + 1 END, '[)')"

  private def importedSql(alias: Frag): Frag = PostgresGazetteerRepository.importedSql(alias)

  private def explicitOnlySql(alias: Frag): Frag = PostgresGazetteerRepository.explicitOnlySql(alias)

  private def placeholderSql(f: Frag): Frag = PostgresGazetteerRepository.placeholderSql(f)

  private def tierSql: Frag = PostgresGazetteerRepository.tierSql(sql"p")

  private def num(v: Option[Long]): Json = v.fold(Json.Null)(Json.fromLong)
  private def txt(v: Option[String]): Json = v.fold(Json.Null)(Json.fromString)
  private def jsonText(doc: Json): String = writeToString[Json](doc)

  private def placeholderMin: Geocode.PlaceholderMin = Geocode.PlaceholderMin.lifted(4)

  final private case class SourceRow(
      key: Gazetteer.SourceInfo.Key,
      kind: String,
      title: Gazetteer.SourceInfo.Title,
      version: Gazetteer.SourceInfo.ImportedVersion,
      sha256: Gazetteer.Extract.Sha256,
      file: Gazetteer.SourceInfo.File,
      url: Option[Gazetteer.Extract.Url],
      licence: Option[Gazetteer.SourceInfo.Licence],
      citation: Option[Gazetteer.SourceInfo.Citation],
      lo: Option[Long],
      hi: Option[Long],
      places: Int,
      names: Int,
      links: Int,
      importedAt: String
  )

  private type sourceRowTuple = (
      (Gazetteer.SourceInfo.Key, String, Gazetteer.SourceInfo.Title, Gazetteer.SourceInfo.ImportedVersion),
      (
          Gazetteer.Extract.Sha256,
          Gazetteer.SourceInfo.File,
          Option[Gazetteer.Extract.Url],
          Option[Gazetteer.SourceInfo.Licence]
      ),
      (Option[Gazetteer.SourceInfo.Citation], Option[Long], Option[Long], Int),
      (Int, Int, String)
  )
  private def sourceRowFromTuple(tuple: sourceRowTuple): SourceRow =
    SourceRow(
      key = tuple._1._1,
      kind = tuple._1._2,
      title = tuple._1._3,
      version = tuple._1._4,
      sha256 = tuple._2._1,
      file = tuple._2._2,
      url = tuple._2._3,
      licence = tuple._2._4,
      citation = tuple._3._1,
      lo = tuple._3._2,
      hi = tuple._3._3,
      places = tuple._3._4,
      names = tuple._4._1,
      links = tuple._4._2,
      importedAt = tuple._4._3
    )

  override def storedSources(using ReadTx): Either[Problems, Vector[GazetteerService.StoredSource]] =
    sql"""SELECT key, kind, title, version, sha256, file, url, licence, citation,
                 lower(period), coalesce(upper(period) - 1, NULL), places, names, links, imported_at::text
          FROM gazetteer_sources ORDER BY key"""
      .query[sourceRowTuple]
      .rows
      .map(_.map(sourceRowFromTuple))
      .flatMap { rows =>
        val read = rows.map(row => Gazetteer.Kind.parse(Gazetteer.Kind.Wire.lifted(row.kind)).map(row -> _))
        NonEmptyVector
          .from(read.collect { case None => () })
          .map(_ =>
            NonEmptyVector.one(
              DatabaseProblem.Unreadable(table = Schema.Table("gazetteer_sources"), column = Schema.Column("kind"))
            )
          )
          .toLeft(read.flatten)
      }
      .map(_.map { (row, kind) =>
        GazetteerService.StoredSource(
          key = row.key,
          kind = kind,
          title = row.title,
          version = row.version,
          sha256 = row.sha256,
          file = row.file,
          url = row.url,
          licence = row.licence,
          citation = row.citation,
          periodStart = row.lo.flatMap(Gazetteer.YearLong.year),
          periodEnd = row.hi.flatMap(Gazetteer.YearLong.year),
          places = count(row.places),
          names = count(row.names),
          links = count(row.links),
          importedAt = Gazetteer.SourceInfo.ImportedAt.lifted(row.importedAt)
        )
      })

  override def recordSource(stored: GazetteerService.StoredSource)(using WriteTx): Either[Problems, Unit] =
    val key = Gazetteer.SourceInfo.Key.rawOf(stored.key)
    val kind = Gazetteer.Kind.Wire.rawOf(Gazetteer.Kind.wireOf(stored.kind))
    val _ =
      sql"""INSERT INTO gazetteer_sources (key, kind, title, version, sha256, file, url, licence, citation, period,
                    places, names, links, imported_at)
                  VALUES ($key, $kind, ${stored.title}, ${stored.version}, ${stored.sha256}, ${stored.file}, ${stored.url},
                    ${stored.licence}, ${stored.citation},
                    ${periodSql(lo = stored.periodStart, hi = stored.periodEnd)}::int8range,
                    (SELECT count(DISTINCT import_ref)::int FROM place_names WHERE import_source = $key),
                    (SELECT count(*)::int FROM place_names WHERE import_source = $key),
                    (SELECT count(*)::int FROM place_links WHERE import_source = $key), now())
                  ON CONFLICT (key) DO UPDATE SET kind = EXCLUDED.kind, title = EXCLUDED.title,
                    version = EXCLUDED.version, sha256 = EXCLUDED.sha256, file = EXCLUDED.file, url = EXCLUDED.url,
                    licence = EXCLUDED.licence, citation = EXCLUDED.citation, period = EXCLUDED.period,
                    places = EXCLUDED.places, names = EXCLUDED.names, links = EXCLUDED.links,
                    imported_at = EXCLUDED.imported_at""".update.written
    Right(())

  override def beginDryRun(apply: GazetteerService.LoadApply)(using WriteTx): Either[Problems, Unit] =
    if GazetteerService.LoadApply.Applies.rawOf(apply.applies) then Right(())
    else
      val _ = sql"SAVEPOINT gaz_dry_run".update.written
      Right(())

  override def endDryRun(apply: GazetteerService.LoadApply)(using WriteTx): Either[Problems, Unit] =
    if GazetteerService.LoadApply.Applies.rawOf(apply.applies) then Right(())
    else
      val _ = sql"ROLLBACK TO SAVEPOINT gaz_dry_run".update.written
      Right(())

  override def beginImport(source: Gazetteer.SourceInfo.Key)(using WriteTx): Either[Problems, Unit] =
    val _ = Gazetteer.SourceInfo.Key.rawOf(source)
    val _ = sql"CREATE UNLOGGED TABLE IF NOT EXISTS gaz_seen (ref text PRIMARY KEY)".update.written
    val _ = sql"TRUNCATE gaz_seen".update.written
    Right(())

  final private case class LinkedRow(scheme: String, eid: String, id: Place.Id, src: Option[String], native: Boolean)

  private type linkedRowTuple = ((String, String, Place.Id), (Option[String], Boolean))
  private def linkedRowFromTuple(tuple: linkedRowTuple): LinkedRow =
    LinkedRow(scheme = tuple._1._1, eid = tuple._1._2, id = tuple._1._3, src = tuple._2._1, native = tuple._2._2)

  override def linkedMatches(identifiers: Vector[Gazetteer.ExternalId])(using
      ReadTx
  ): Either[Problems, Vector[(Gazetteer.ExternalId, Gazetteer.Match)]] =
    if identifiers.isEmpty then Right(Vector.empty)
    else
      val keys = Json.fromValues(identifiers.map { k =>
        Json.obj(
          "scheme" -> Json.fromString(Gazetteer.LinkScheme.Wire.rawOf(Gazetteer.LinkScheme.wireOf(k.scheme))),
          "eid" -> Json.fromString(Gazetteer.ExternalId.Id.rawOf(k.externalId))
        )
      })
      sql"""SELECT DISTINCT k.scheme, k.eid, p.id, p.import_source,
                   (l.import_source = '' OR (l.import_source = p.import_source AND l.import_ref = p.import_ref))
            FROM jsonb_to_recordset(${jsonText(keys)}::jsonb) AS k(scheme text, eid text)
            JOIN place_links l ON l.scheme = k.scheme AND l.external_id = k.eid
            JOIN places p ON p.id = l.place_id"""
        .query[linkedRowTuple]
        .rows
        .map(_.map(linkedRowFromTuple))
        .map(_.flatMap { row =>
          val scheme = row.scheme
          val eid = row.eid
          val id = row.id
          val src = row.src
          val native = row.native
          Gazetteer.LinkScheme
            .parse(Gazetteer.LinkScheme.Wire.lifted(scheme))
            .map { parsed =>
              (
                Gazetteer.ExternalId(parsed, Gazetteer.ExternalId.Id.lifted(eid)),
                Gazetteer.Match(
                  placeId = id,
                  importSource = src,
                  native = if native then Gazetteer.Match.Native.Native else Gazetteer.Match.Native.Foreign
                )
              )
            }
            .toVector
        })

  final private case class StoredRow(id: Place.Id, src: Option[String], ref: Option[String])

  private type storedRowTuple = (Place.Id, Option[String], Option[String])
  private def storedRowFromTuple(tuple: storedRowTuple): StoredRow =
    StoredRow(id = tuple._1, src = tuple._2, ref = tuple._3)

  override def storedPlaces(
      placeIds: Vector[Place.Id],
      source: Gazetteer.SourceInfo.Key,
      refs: Vector[Gazetteer.GazRecord.Ref]
  )(using
      ReadTx
  ): Either[Problems, Vector[GazetteerService.StoredPlace]] =
    if placeIds.isEmpty && refs.isEmpty then Right(Vector.empty)
    else
      val key = Gazetteer.SourceInfo.Key.rawOf(source)
      sql"""SELECT id, import_source, import_ref FROM places
            WHERE id = ANY($placeIds::text[]) OR (import_source = $key AND import_ref = ANY($refs::text[]))"""
        .query[storedRowTuple]
        .rows
        .map(_.map(storedRowFromTuple))
        .map(_.map { row =>
          val id = row.id
          val src = row.src
          val ref = row.ref
          GazetteerService.StoredPlace(
            id = id,
            importSource = src.map(Gazetteer.SourceInfo.Key.lifted),
            importRef = ref.map(Gazetteer.GazRecord.Ref.lifted)
          )
        })

  override def pruneCandidates(source: Gazetteer.SourceInfo.Key, kinds: Set[Gazetteer.PointAreaKinds])(using
      ReadTx
  ): Either[Problems, Vector[Place.Id]] =
    val key = Gazetteer.SourceInfo.Key.rawOf(source)
    val kindWires = kinds.toVector
    sql"""SELECT p.id FROM places p
          WHERE p.import_source = $key AND p.kind = ANY($kindWires::text[])
            AND (p.geom IS NULL OR ST_Dimension(p.geom) = 0)
            AND NOT EXISTS (SELECT 1 FROM attestations t WHERE t.target_type = 'place' AND t.target_id = p.id)
            AND NOT EXISTS (SELECT 1 FROM asset_links t WHERE t.target_type = 'place' AND t.target_id = p.id)
            AND NOT EXISTS (SELECT 1 FROM place_overrides o WHERE o.place_id = p.id)
          ORDER BY p.id"""
      .query[Place.Id]
      .rows

  override def pinnedByAttestations(ids: Vector[Place.Id])(using ReadTx): Either[Problems, Set[Place.Id]] =
    if ids.isEmpty then Right(Set.empty)
    else
      sql"""SELECT target_id FROM attestations WHERE target_type = 'place' AND target_id = ANY($ids::text[])
            UNION SELECT target_id FROM asset_links WHERE target_type = 'place' AND target_id = ANY($ids::text[])"""
        .query[Place.Id]
        .rows
        .map(_.toSet)

  override def deleteImportedPlaces(ids: Vector[Place.Id], source: Gazetteer.SourceInfo.Key)(using
      WriteTx
  ): Either[Problems, Gazetteer.Count] =
    if ids.isEmpty then Right(count(0))
    else
      val key = Gazetteer.SourceInfo.Key.rawOf(source)
      Right(count(sql"DELETE FROM places WHERE id = ANY($ids::text[]) AND import_source = $key".update.written))

  override def deleteImportedRows(source: Gazetteer.SourceInfo.Key, refs: Vector[Gazetteer.GazRecord.Ref])(using
      WriteTx
  ): Either[Problems, (Gazetteer.Count, Gazetteer.Count, Gazetteer.Count)] =
    if refs.isEmpty then Right((count(0), count(0), count(0)))
    else
      val key = Gazetteer.SourceInfo.Key.rawOf(source)
      val names =
        sql"DELETE FROM place_names WHERE import_source = $key AND import_ref = ANY($refs::text[])".update.written
      val links =
        sql"DELETE FROM place_links WHERE import_source = $key AND import_ref = ANY($refs::text[])".update.written
      val descs =
        sql"DELETE FROM place_descriptions WHERE import_source = $key AND import_ref = ANY($refs::text[])".update.written
      Right((count(names), count(links), count(descs)))

  override def writeImportedPlaces(
      rows: Vector[(Gazetteer.GazRecord, Place.Id)],
      source: Gazetteer.SourceInfo.Key,
      version: Gazetteer.LoadCounts.Version,
      windowYears: Gazetteer.WindowYears
  )(using WriteTx)(using creator: Creator): Either[Problems, (Gazetteer.Count, Gazetteer.Count)] =
    if rows.isEmpty then Right((count(0), count(0)))
    else
      val key = Gazetteer.SourceInfo.Key.rawOf(source)
      val ver = Gazetteer.LoadCounts.Version.rawOf(version)
      val doc = Json.fromValues(rows.map { (r, id) =>
        val v = Gazetteer.validity(source, r.span, windowYears)
        Json.obj(
          "id" -> Json.fromString(Place.Id.rawOf(id)),
          "label" -> Json.fromString(Gazetteer.GazRecord.Label.rawOf(r.label)),
          "kind" -> Json.fromString(Gazetteer.GazRecord.Kind.rawOf(r.kind)),
          "gjson" -> txt(r.geometry.collect { case Gazetteer.GazGeometry.GeoJson(t) =>
            Gazetteer.GazGeometry.GeoJson.Text.rawOf(t)
          }),
          "gwkt" -> txt(r.geometry.collect { case Gazetteer.GazGeometry.Wkt(t) =>
            Gazetteer.GazGeometry.Wkt.Text.rawOf(t)
          }),
          "lo" -> num(v.from.map(Gazetteer.YearLong.rawOf)),
          "hi" -> num(v.to.map(Gazetteer.YearLong.rawOf)),
          "su" -> Json.fromBoolean(Place.StartUnknown.rawOf(v.startUnknown)),
          "source" -> txt(r.source.map(Gazetteer.GazRecord.Source.rawOf)),
          "props" -> txt(r.properties.map(Gazetteer.GazRecord.Properties.rawOf)),
          "ref" -> Json.fromString(Gazetteer.GazRecord.Ref.rawOf(r.ref))
        )
      })
      val out = sql"""INSERT INTO places (id, label, kind, geom, period, source, properties, dataset,
                                    import_source, import_ref, import_version, start_unknown, creator, created_at)
                SELECT d.id, d.label, d.kind,
                       CASE WHEN d.gjson IS NOT NULL THEN ST_SetSRID(ST_GeomFromGeoJSON(d.gjson), 4326)
                            WHEN d.gwkt IS NOT NULL THEN ST_GeomFromText(d.gwkt, 4326) END,
                       ${range(
          lo = sql"d.lo",
          hi = sql"d.hi"
        )}, d.source, d.props::jsonb, 'seed', $key, d.ref, $ver, d.su,
                       ${StoredCreator.column(creator)}, now()
                FROM jsonb_to_recordset(${jsonText(doc)}::jsonb)
                  AS d(id text, label text, kind text, gjson text, gwkt text, lo bigint, hi bigint, su boolean,
                       source text, props text, ref text)
                ON CONFLICT (id) DO UPDATE SET label = EXCLUDED.label, kind = EXCLUDED.kind, geom = EXCLUDED.geom,
                  period = EXCLUDED.period, source = EXCLUDED.source, properties = EXCLUDED.properties,
                  import_source = EXCLUDED.import_source, import_ref = EXCLUDED.import_ref,
                  import_version = EXCLUDED.import_version, start_unknown = EXCLUDED.start_unknown
                WHERE (places.label, places.kind, places.period, places.source, places.properties,
                       places.import_source, places.import_ref, places.import_version, places.start_unknown)
                      IS DISTINCT FROM
                      (EXCLUDED.label, EXCLUDED.kind, EXCLUDED.period, EXCLUDED.source, EXCLUDED.properties,
                       EXCLUDED.import_source, EXCLUDED.import_ref, EXCLUDED.import_version, EXCLUDED.start_unknown)
                   OR NOT ST_OrderingEquals(coalesce(places.geom, 'POINT EMPTY'::geometry),
                                            coalesce(EXCLUDED.geom, 'POINT EMPTY'::geometry))
                RETURNING (xmax = 0)""".query[Boolean].rows
      out.map(os => (count(os.count(identity)), count(os.count(!_))))

  override def writeImportedNames(
      rows: Vector[(Gazetteer.GazRecord, Place.Id)],
      source: Gazetteer.SourceInfo.Key,
      version: Gazetteer.LoadCounts.Version
  )(using WriteTx): Either[Problems, (Gazetteer.Count, Gazetteer.Count, Gazetteer.Count)] =
    if rows.isEmpty then Right((count(0), count(0), count(0)))
    else
      val key = Gazetteer.SourceInfo.Key.rawOf(source)
      val ver = Gazetteer.LoadCounts.Version.rawOf(version)
      val doc = Json.fromValues(rows.flatMap { (r, id) =>
        r.names.map(n =>
          Json.obj(
            "pid" -> Json.fromString(Place.Id.rawOf(id)),
            "name" -> Json.fromString(Gazetteer.GazName.Name.rawOf(n.name)),
            "lang" -> Json.fromString(n.lang.fold("")(Gazetteer.GazName.Lang.rawOf)),
            "lo" -> num(n.span.start.map(Gazetteer.YearLong.rawOf)),
            "hi" -> num(n.span.end.map(Gazetteer.YearLong.rawOf)),
            "cite" -> txt(n.citation.map(Gazetteer.GazName.Citation.rawOf)),
            "ref" -> Json.fromString(Gazetteer.GazRecord.Ref.rawOf(r.ref))
          )
        )
      })
      val text = jsonText(doc)
      val refs = rows.map(_._1.ref)
      val removed = sql"""DELETE FROM place_names n
              WHERE n.import_source = $key AND n.import_ref = ANY($refs::text[])
                AND NOT EXISTS (
                  SELECT 1 FROM jsonb_to_recordset($text::jsonb) AS d(pid text, name text, lang text, ref text)
                  WHERE d.pid = n.place_id AND d.name = n.name AND d.lang = n.lang AND d.ref = n.import_ref)""".update.written
      val out =
        sql"""INSERT INTO place_names (place_id, name, lang, period, import_source, import_ref, import_version, citation)
              SELECT d.pid, d.name, d.lang, ${range(lo = sql"d.lo", hi = sql"d.hi")}, $key, d.ref, $ver, d.cite
              FROM jsonb_to_recordset($text::jsonb)
                AS d(pid text, name text, lang text, lo bigint, hi bigint, cite text, ref text)
              ON CONFLICT (place_id, name, lang, import_source, import_ref) DO UPDATE SET
                period = EXCLUDED.period, import_version = EXCLUDED.import_version, citation = EXCLUDED.citation
              WHERE (place_names.period, place_names.import_version, place_names.citation)
                    IS DISTINCT FROM (EXCLUDED.period, EXCLUDED.import_version, EXCLUDED.citation)
              RETURNING (xmax = 0)""".query[Boolean].rows
      out.map(os => (count(os.count(identity)), count(removed), count(os.count(!_))))

  override def writeImportedLinks(
      rows: Vector[(Gazetteer.GazRecord, Place.Id)],
      source: Gazetteer.SourceInfo.Key,
      version: Gazetteer.LoadCounts.Version
  )(using WriteTx): Either[Problems, (Gazetteer.Count, Gazetteer.Count, Gazetteer.Count)] =
    if rows.isEmpty then Right((count(0), count(0), count(0)))
    else
      val key = Gazetteer.SourceInfo.Key.rawOf(source)
      val ver = Gazetteer.LoadCounts.Version.rawOf(version)
      val doc = Json.fromValues(rows.flatMap { (r, id) =>
        Gazetteer.GazRecord.placeLinks(r).map { l =>
          val own = r.own.contains(l.id)
          Json.obj(
            "pid" -> Json.fromString(Place.Id.rawOf(id)),
            "scheme" -> Json.fromString(Gazetteer.LinkScheme.Wire.rawOf(Gazetteer.LinkScheme.wireOf(l.id.scheme))),
            "eid" -> Json.fromString(Gazetteer.ExternalId.Id.rawOf(l.id.externalId)),
            "rel" -> Json.fromString(Gazetteer.LinkMatch.Wire.rawOf(Gazetteer.LinkMatch.wireOf(l.relation))),
            "ref" -> Json.fromString(Gazetteer.GazRecord.Ref.rawOf(r.ref)),
            "cls" -> txt(r.itemClass.filter(_ => own).map(Gazetteer.GazRecord.ItemClass.rawOf)),
            "gjson" -> txt(r.geometry.filter(_ => own).collect { case Gazetteer.GazGeometry.GeoJson(t) =>
              Gazetteer.GazGeometry.GeoJson.Text.rawOf(t)
            }),
            "gwkt" -> txt(r.geometry.filter(_ => own).collect { case Gazetteer.GazGeometry.Wkt(t) =>
              Gazetteer.GazGeometry.Wkt.Text.rawOf(t)
            }),
            "lo" -> num(r.span.start.filter(_ => own).map(Gazetteer.YearLong.rawOf)),
            "hi" -> num(r.span.end.filter(_ => own).map(Gazetteer.YearLong.rawOf)),
            "dated" -> Json.fromBoolean(own && (r.span.start.isDefined || r.span.end.isDefined))
          )
        }
      })
      val text = jsonText(doc)
      val refs = rows.map(_._1.ref)
      val removed = sql"""DELETE FROM place_links l
              WHERE l.import_source = $key AND l.import_ref = ANY($refs::text[])
                AND NOT EXISTS (
                  SELECT 1 FROM jsonb_to_recordset($text::jsonb) AS d(pid text, scheme text, eid text, ref text)
                  WHERE d.pid = l.place_id AND d.scheme = l.scheme AND d.eid = l.external_id AND d.ref = l.import_ref)""".update.written
      val out =
        sql"""INSERT INTO place_links (place_id, scheme, external_id, relation, import_source, import_ref, import_version,
                                       item_class, item_geom, item_period)
              SELECT DISTINCT ON (d.pid, d.scheme, d.eid) d.pid, d.scheme, d.eid, d.rel, $key, d.ref, $ver,
                     d.cls, CASE WHEN GeometryType(g.geom) = 'POINT' THEN g.geom END,
                     CASE WHEN d.dated THEN ${range(lo = sql"d.lo", hi = sql"d.hi")} END
              FROM jsonb_to_recordset($text::jsonb)
                AS d(pid text, scheme text, eid text, rel text, ref text, cls text, gjson text, gwkt text,
                     lo bigint, hi bigint, dated boolean)
              CROSS JOIN LATERAL (SELECT CASE WHEN d.gjson IS NOT NULL THEN ST_SetSRID(ST_GeomFromGeoJSON(d.gjson), 4326)
                                              WHEN d.gwkt IS NOT NULL THEN ST_GeomFromText(d.gwkt, 4326) END AS geom) g
              ORDER BY d.pid, d.scheme, d.eid, d.ref
              ON CONFLICT (place_id, scheme, external_id) DO UPDATE SET
                relation = CASE WHEN place_links.import_source = '' THEN place_links.relation ELSE EXCLUDED.relation END,
                import_version = CASE WHEN place_links.import_source = '' THEN place_links.import_version
                                      ELSE EXCLUDED.import_version END,
                item_class = EXCLUDED.item_class, item_geom = EXCLUDED.item_geom, item_period = EXCLUDED.item_period
              WHERE (place_links.import_source = EXCLUDED.import_source AND place_links.import_ref = EXCLUDED.import_ref
                     AND (place_links.relation, place_links.import_version, place_links.item_class,
                          place_links.item_geom, place_links.item_period)
                         IS DISTINCT FROM (EXCLUDED.relation, EXCLUDED.import_version, EXCLUDED.item_class,
                          EXCLUDED.item_geom, EXCLUDED.item_period))
                 OR (place_links.import_source = '' AND EXCLUDED.item_class IS NOT NULL
                     AND (place_links.item_class, place_links.item_geom, place_links.item_period)
                         IS DISTINCT FROM (EXCLUDED.item_class, EXCLUDED.item_geom, EXCLUDED.item_period))
              RETURNING (xmax = 0)""".query[Boolean].rows
      out.map(os => (count(os.count(identity)), count(removed), count(os.count(!_))))

  override def writeImportedDescriptions(
      rows: Vector[(Gazetteer.GazRecord, Place.Id)],
      source: Gazetteer.SourceInfo.Key,
      version: Gazetteer.LoadCounts.Version
  )(using WriteTx): Either[Problems, (Gazetteer.Count, Gazetteer.Count, Gazetteer.Count)] =
    if rows.isEmpty then Right((count(0), count(0), count(0)))
    else
      val key = Gazetteer.SourceInfo.Key.rawOf(source)
      val ver = Gazetteer.LoadCounts.Version.rawOf(version)
      val doc = Json.fromValues(rows.flatMap { (r, id) =>
        r.descriptions
          .distinctBy(_.lang)
          .map(d =>
            Json.obj(
              "pid" -> Json.fromString(Place.Id.rawOf(id)),
              "lang" -> Json.fromString(d.lang.fold("")(Gazetteer.GazDescription.Lang.rawOf)),
              "text" -> Json.fromString(Gazetteer.GazDescription.Text.rawOf(d.text)),
              "ref" -> Json.fromString(Gazetteer.GazRecord.Ref.rawOf(r.ref))
            )
          )
      })
      val text = jsonText(doc)
      val refs = rows.map(_._1.ref)
      val removed = sql"""DELETE FROM place_descriptions x
              WHERE x.import_source = $key AND x.import_ref = ANY($refs::text[])
                AND NOT EXISTS (
                  SELECT 1 FROM jsonb_to_recordset($text::jsonb) AS d(pid text, lang text, ref text)
                  WHERE d.pid = x.place_id AND d.lang = x.lang AND d.ref = x.import_ref)""".update.written
      val out = sql"""INSERT INTO place_descriptions (place_id, lang, text, import_source, import_ref, import_version)
              SELECT d.pid, d.lang, d.text, $key, d.ref, $ver
              FROM jsonb_to_recordset($text::jsonb) AS d(pid text, lang text, text text, ref text)
              ON CONFLICT (place_id, lang, import_source, import_ref) DO UPDATE SET
                text = EXCLUDED.text, import_version = EXCLUDED.import_version
              WHERE (place_descriptions.text, place_descriptions.import_version)
                    IS DISTINCT FROM (EXCLUDED.text, EXCLUDED.import_version)
              RETURNING (xmax = 0)""".query[Boolean].rows
      out.map(os => (count(os.count(identity)), count(removed), count(os.count(!_))))

  override def recordSeen(records: Vector[Gazetteer.GazRecord])(using WriteTx): Either[Problems, Unit] =
    if records.isEmpty then Right(())
    else
      val refs = records.map(_.ref)
      val _ = sql"INSERT INTO gaz_seen SELECT unnest($refs::text[]) ON CONFLICT DO NOTHING".update.written
      Right(())

  override def sweepImport(source: Gazetteer.SourceInfo.Key, apply: GazetteerService.LoadApply)(using
      WriteTx
  ): Either[Problems, Gazetteer.LoadCounts] =
    val _ = GazetteerService.LoadApply.Applies.rawOf(apply.applies)
    val key = Gazetteer.SourceInfo.Key.rawOf(source)
    val names = sql"""DELETE FROM place_names n WHERE n.import_source = $key
                      AND NOT EXISTS (SELECT 1 FROM gaz_seen s WHERE s.ref = n.import_ref)""".update.written
    val links = sql"""DELETE FROM place_links l WHERE l.import_source = $key
                      AND NOT EXISTS (SELECT 1 FROM gaz_seen s WHERE s.ref = l.import_ref)""".update.written
    val descs = sql"""DELETE FROM place_descriptions d WHERE d.import_source = $key
                      AND NOT EXISTS (SELECT 1 FROM gaz_seen s WHERE s.ref = d.import_ref)""".update.written
    val places = sql"""DELETE FROM places p WHERE p.import_source = $key
                       AND NOT EXISTS (SELECT 1 FROM gaz_seen s WHERE s.ref = p.import_ref)""".update.written
    Right(
      Gazetteer.LoadCounts(
        source,
        Gazetteer.LoadCounts.Version.lifted(""),
        namesRemoved = count(names),
        linksRemoved = count(links),
        placesRemoved = count(places),
        descriptionsRemoved = count(descs)
      )
    )

  override def suppressedIds(ids: Vector[Place.Id])(using ReadTx): Either[Problems, Set[Place.Id]] =
    if ids.isEmpty then Right(Set.empty)
    else
      sql"""SELECT id FROM place_removals WHERE id = ANY($ids::text[])
            UNION
            SELECT alias FROM place_aliases a WHERE a.alias = ANY($ids::text[])
              AND NOT EXISTS (SELECT 1 FROM places p WHERE p.id = a.alias)"""
        .query[Place.Id]
        .rows
        .map(_.toSet)

  override def upsertTextPlaces(rows: Vector[(Gazetteer.GazRecord, Place.Id)], dataset: GazetteerService.Dataset)(using
      WriteTx
  )(using creator: Creator): Either[Problems, Unit] =
    if rows.isEmpty then Right(())
    else
      val doc = Json.fromValues(rows.map { (r, id) =>
        val mark = exchange.filter(_ => dataset == GazetteerService.Dataset.Local).map(_.fresh(creator))
        Json.obj(
          "uid" -> txt(mark.map(_.uid.toString)),
          "origin" -> txt(mark.map(_.origin.toString)),
          "id" -> Json.fromString(Place.Id.rawOf(id)),
          "label" -> Json.fromString(Gazetteer.GazRecord.Label.rawOf(r.label)),
          "kind" -> Json.fromString(Gazetteer.GazRecord.Kind.rawOf(r.kind)),
          "gjson" -> txt(r.geometry.collect { case Gazetteer.GazGeometry.GeoJson(t) =>
            Gazetteer.GazGeometry.GeoJson.Text.rawOf(t)
          }),
          "gwkt" -> txt(r.geometry.collect { case Gazetteer.GazGeometry.Wkt(t) =>
            Gazetteer.GazGeometry.Wkt.Text.rawOf(t)
          }),
          "lo" -> num(r.span.start.map(Gazetteer.YearLong.rawOf)),
          "hi" -> num(r.span.end.map(Gazetteer.YearLong.rawOf)),
          "source" -> txt(r.source.map(Gazetteer.GazRecord.Source.rawOf)),
          "props" -> txt(r.properties.map(Gazetteer.GazRecord.Properties.rawOf))
        )
      })
      val ds = GazetteerService.Dataset.Wire.rawOf(GazetteerService.Dataset.wireOf(dataset))
      val _ =
        sql"""INSERT INTO places (id, label, kind, geom, period, source, properties, dataset, creator, created_at, uid, origin)
            SELECT d.id, d.label, d.kind,
                   CASE WHEN d.gjson IS NOT NULL THEN ST_SetSRID(ST_GeomFromGeoJSON(d.gjson), 4326)
                        WHEN d.gwkt IS NOT NULL THEN ST_GeomFromText(d.gwkt, 4326) END,
                   ${range(lo = sql"d.lo", hi = sql"d.hi")}, d.source, d.props::jsonb, $ds,
                   ${StoredCreator.column(creator)}, now(), coalesce(d.uid::uuid, uuidv7()),
                   coalesce(d.origin::uuid, histmersion_instance_id())
            FROM jsonb_to_recordset(${jsonText(doc)}::jsonb)
              AS d(id text, label text, kind text, gjson text, gwkt text, lo bigint, hi bigint, source text, props text, uid text, origin text)
            ON CONFLICT (id) DO UPDATE SET
              label = EXCLUDED.label, kind = EXCLUDED.kind, geom = EXCLUDED.geom,
              period = EXCLUDED.period, source = EXCLUDED.source,
              properties = EXCLUDED.properties, dataset = EXCLUDED.dataset""".update.written
      Right(())

  override def linkSeedIds(ids: Vector[Place.Id])(using WriteTx): Either[Problems, Unit] =
    if ids.isEmpty then Right(())
    else
      val _ = sql"""INSERT INTO place_links (place_id, scheme, external_id, relation)
            SELECT id, scheme, ext, rel FROM (
              SELECT id, 'pleiades' AS scheme, substring(properties->>'pleiades_uri' FROM '/places/([0-9]+)') AS ext,
                     'exact_match' AS rel FROM places WHERE id = ANY($ids::text[]) AND import_source IS NULL
              UNION ALL
              SELECT id, 'pleiades', CASE WHEN id ~ '^pleiades_[0-9]' AND substring(id FROM 10) !~ '[^0-9]' THEN substring(id FROM 10) END, 'exact_match' FROM places
                WHERE id = ANY($ids::text[]) AND import_source IS NULL
              UNION ALL
              SELECT id, 'wikidata', CASE WHEN properties->>'wikidata' ~* '^Q[0-9]' AND substring(properties->>'wikidata' FROM 2) !~ '[^0-9]' THEN upper(properties->>'wikidata') END, 'exact_match' FROM places
                WHERE id = ANY($ids::text[]) AND import_source IS NULL
              UNION ALL
              SELECT id, 'geonames', CASE WHEN properties->>'geonames' ~ '^[0-9]' AND properties->>'geonames' !~ '[^0-9]' THEN properties->>'geonames' END, 'exact_match' FROM places
                WHERE id = ANY($ids::text[]) AND import_source IS NULL
              UNION ALL
              SELECT id, 'wikidata', substring(source FROM 'Wikidata (Q[0-9]+)'), 'close_match' FROM places
                WHERE id = ANY($ids::text[]) AND import_source IS NULL
            ) s WHERE ext IS NOT NULL
            ON CONFLICT DO NOTHING""".update.written
      Right(())

  override def deleteTextNamesAndRelations(ids: Vector[Place.Id])(using WriteTx): Either[Problems, Unit] =
    if ids.isEmpty then Right(())
    else
      val _ =
        sql"DELETE FROM place_names WHERE place_id = ANY($ids::text[]) AND NOT manual AND import_source = ''".update.written
      val _ = sql"DELETE FROM place_relations WHERE child_id = ANY($ids::text[])".update.written
      Right(())

  override def insertTextNames(names: Vector[(Place.Id, Gazetteer.GazName)])(using WriteTx): Either[Problems, Unit] =
    if names.isEmpty then Right(())
    else
      val doc = Json.fromValues(names.map { (pid, n) =>
        Json.obj(
          "pid" -> Json.fromString(Place.Id.rawOf(pid)),
          "name" -> Json.fromString(Gazetteer.GazName.Name.rawOf(n.name)),
          "lang" -> Json.fromString(n.lang.fold("")(Gazetteer.GazName.Lang.rawOf)),
          "lo" -> num(n.span.start.map(Gazetteer.YearLong.rawOf)),
          "hi" -> num(n.span.end.map(Gazetteer.YearLong.rawOf))
        )
      })
      val _ = sql"""INSERT INTO place_names (place_id, name, lang, period)
            SELECT d.pid, d.name, d.lang, ${range(lo = sql"d.lo", hi = sql"d.hi")}
            FROM jsonb_to_recordset(${jsonText(doc)}::jsonb)
              AS d(pid text, name text, lang text, lo bigint, hi bigint)
            ON CONFLICT (place_id, name, lang, import_source, import_ref) DO UPDATE SET period = EXCLUDED.period""".update.written
      Right(())

  override def insertTextRelations(relations: Vector[Place.Relation])(using WriteTx): Either[Problems, Unit] =
    if relations.isEmpty then
      stamped()
      Right(())
    else
      val doc = Json.fromValues(
        relations.map(r =>
          Json.obj(
            "child" -> Json.fromString(Place.Id.rawOf(r.childId)),
            "parent" -> Json.fromString(Place.Id.rawOf(r.parentId)),
            "kind" -> Json.fromString(Place.Relation.Kind.rawOf(r.kind)),
            "lo" -> num(r.period.start.map(Gazetteer.YearLong.rawOf)),
            "hi" -> num(r.period.end.map(Gazetteer.YearLong.rawOf))
          )
        )
      )
      val _ = sql"""INSERT INTO place_relations (child_id, parent_id, kind, period)
            SELECT d.child, d.parent, d.kind, ${range(lo = sql"d.lo", hi = sql"d.hi")}
            FROM jsonb_to_recordset(${jsonText(doc)}::jsonb)
              AS d(child text, parent text, kind text, lo bigint, hi bigint)
            ON CONFLICT (child_id, parent_id, kind) DO UPDATE SET period = EXCLUDED.period""".update.written
      stamped()
      Right(())

  override def deleteRelations(ids: Vector[Place.Id])(using WriteTx): Either[Problems, Unit] =
    if ids.isEmpty then Right(())
    else
      val _ = sql"DELETE FROM place_relations WHERE child_id = ANY($ids::text[])".update.written
      Right(())

  override def existingPlaceIds(ids: Vector[Place.Id])(using ReadTx): Either[Problems, Set[Place.Id]] =
    if ids.isEmpty then Right(Set.empty)
    else sql"SELECT id FROM places WHERE id = ANY($ids::text[])".query[Place.Id].rows.map(_.toSet)

  override def rebuildFindings(toleranceKm: GazetteerService.ToleranceKm)(using
      WriteTx
  ): Either[Problems, Gazetteer.RebuildResult] =
    val _ = sql"LOCK TABLE findings IN SHARE MODE".update.written
    val _ = sql"LOCK TABLE finding_places IN EXCLUSIVE MODE".update.written
    val _ = sql"DELETE FROM finding_places".update.written
    val (byGeometry, byName) = insertAssignments(toleranceKm, None)
    for
      links <- sql"SELECT count(*)::int FROM finding_places".query[Int].rows
      located <- sql"SELECT count(DISTINCT finding_id)::int FROM finding_places".query[Int].rows
      total <- sql"SELECT count(*)::int FROM findings".query[Int].rows
      placesN <- sql"SELECT count(*)::int FROM places".query[Int].rows
    yield Gazetteer.RebuildResult(
      links = count(links.headOption.getOrElse(0)),
      byGeometry = Gazetteer.Count.lifted(byGeometry.toLong),
      byName = Gazetteer.Count.lifted(byName.toLong),
      located = count(located.headOption.getOrElse(0)),
      unlocated = count(total.headOption.getOrElse(0) - located.headOption.getOrElse(0)),
      places = count(placesN.headOption.getOrElse(0))
    )

  def materialisePlaces(ids: Vector[Place.Id], toleranceKm: GazetteerService.ToleranceKm)(using
      WriteTx
  ): Either[Problems, Unit] =
    if ids.isEmpty then Right(())
    else
      val _ = sql"LOCK TABLE findings IN SHARE MODE".update.written
      val _ = sql"DELETE FROM finding_places WHERE place_id = ANY($ids::text[])".update.written
      val _ = insertAssignments(toleranceKm, Some(ids))
      Right(())

  private def selectedPlace(alias: Frag, ids: Option[Vector[Place.Id]]): Frag =
    ids.fold(sql"true")(selected => sql"$alias.id = ANY($selected::text[])")

  def materialiseSources(sources: Vector[Id[Record]], toleranceKm: GazetteerService.ToleranceKm)(using
      WriteTx
  ): Either[Problems, Unit] =
    if sources.isEmpty then Right(())
    else
      val selected = sql"EXISTS (SELECT 1 FROM sources s WHERE s.citekey = f.citekey AND s.uid = ANY($sources::uuid[]))"
      val _ = sql"LOCK TABLE findings IN SHARE MODE".update.written
      val _ =
        sql"""DELETE FROM finding_places p USING findings f WHERE f.id = p.finding_id AND $selected""".update.written
      val _ = insertAssignments(toleranceKm, None, selected)
      Right(())

  private def insertAssignments(
      toleranceKm: GazetteerService.ToleranceKm,
      ids: Option[Vector[Place.Id]],
      selected: Frag = sql"true"
  )(using
      WriteTx
  ): (Int, Int) =
    val meters = GazetteerService.ToleranceKm.rawOf(toleranceKm).max(0.0) * 1000.0
    val degrees = GazetteerService.ToleranceKm.rawOf(toleranceKm).max(0.0) / 111.32
    val (phIds, phNamed) = placeholders(selected)
    val phResolved = phNamed.map(_._1).distinct
    val byArea = sql"""INSERT INTO finding_places (finding_id, place_id)
            SELECT f.id, p.id FROM findings f JOIN places p ON ST_CoveredBy(f.geom, p.geom)
            WHERE ${selectedPlace(
        sql"p",
        ids
      )} AND $selected AND f.geom IS NOT NULL AND p.geom IS NOT NULL AND ST_Dimension(p.geom) > 0
              AND NOT ${importedSql(sql"p")}
              AND NOT (f.id = ANY($phResolved::text[]))
              AND (f.period IS NULL OR f.period && p.period)
            ON CONFLICT DO NOTHING""".update.written
    val byPoint = sql"""INSERT INTO finding_places (finding_id, place_id)
            SELECT f.id, p.id FROM findings f JOIN places p
              ON p.geom && ST_Expand(f.geom, $degrees / greatest(cos(radians(ST_Y(f.geom))), 0.01))
            WHERE ${selectedPlace(
        sql"p",
        ids
      )} AND $selected AND f.geom IS NOT NULL AND p.geom IS NOT NULL AND ST_Dimension(p.geom) = 0
              AND NOT ${importedSql(sql"p")}
              AND NOT ${explicitOnlySql(sql"p")}
              AND NOT (f.id = ANY($phIds::text[]))
              AND ST_DWithin(f.geom::geography, p.geom::geography, $meters)
              AND (f.period IS NULL OR f.period && p.period)
            ON CONFLICT DO NOTHING""".update.written
    val byGeocode = sql"""INSERT INTO finding_places (finding_id, place_id)
            SELECT f.id, p.id FROM findings f JOIN places p ON p.geom && ST_Expand(f.geom, 1e-7)
            WHERE ${selectedPlace(sql"p", ids)} AND $selected AND f.geom IS NOT NULL
              AND CASE WHEN GeometryType(p.geom) = 'POINT'
                       THEN abs(ST_X(p.geom) - ST_X(f.geom)) < 1e-7 AND abs(ST_Y(p.geom) - ST_Y(f.geom)) < 1e-7
                       ELSE false END
              AND (${importedSql(sql"p")}
                   OR (${explicitOnlySql(sql"p")} AND NOT coalesce(p.location_precision = 'grid-cell', false)))
              AND (f.period IS NULL OR f.period && p.period)
            ON CONFLICT DO NOTHING""".update.written
    val byName = sql"""INSERT INTO finding_places (finding_id, place_id)
            SELECT DISTINCT f.id, p.id
            FROM findings f
            JOIN place_names n ON lower(n.name) = lower(f.region_name)
            JOIN places p ON p.id = n.place_id
            WHERE ${selectedPlace(
        sql"p",
        ids
      )} AND $selected AND f.geom IS NULL AND f.region_name IS NOT NULL AND f.region_name <> ''
              AND NOT ${importedSql(sql"p")}
              AND NOT ${explicitOnlySql(sql"p")}
              AND (f.period IS NULL OR f.period && p.period)
              AND (f.period IS NULL OR f.period && n.period)
            ON CONFLICT DO NOTHING""".update.written
    val byPh = byPlaceholder(phNamed, ids, selected)
    val byRes = byResolution(ids, selected)
    (byArea + byPoint + byGeocode + byPh, byName + byRes)

  final private case class PlaceholderRow(id: SqlText, name: Option[String], lo: Option[Long], hi: Option[Long])

  private type placeholderRowTuple = (SqlText, Option[String], Option[Long], Option[Long])
  private def placeholderRowFromTuple(tuple: placeholderRowTuple): PlaceholderRow =
    PlaceholderRow(id = tuple._1, name = tuple._2, lo = tuple._3, hi = tuple._4)

  private type FindingName = (String, Option[Long], Option[Long])

  private def resolveNames(names: Vector[FindingName], hint: Geocode.KindHint)(using
      ReadTx
  ): Map[FindingName, Place.Id] =
    val asked = names.distinct.map(key =>
      (key, Geocode.Attempt.Name.lifted(key._1), Geocode.periodOf(from = yearOf(key._2), to = yearOf(key._3)))
    )
    @tailrec def loop(
        rest: List[(FindingName, Geocode.Attempt.Name, Option[Place.Period])],
        known: Geocoding.Remembered,
        found: Map[FindingName, Place.Id]
    ): Map[FindingName, Place.Id] = rest match
      case Nil                        => found
      case (key, name, at) :: pending =>
        val resolved = Geocoding.remembering(this, known, name, hint, at, placeholderMin)
        loop(
          pending,
          resolved.remembered,
          resolved.resolution.fold(found)(chosen => found.updated(key, chosen.placeId))
        )
    if asked.isEmpty then Map.empty
    else
      val prefetched = Geocoding.Remembered
        .prefetched(this, asked.map(entry => entry._2 -> entry._3), placeholderMin)
        .getOrElse(Geocoding.Remembered.empty)
      loop(asked.toList, prefetched, Map.empty)

  private def yearOf(bound: Option[Long]): Option[Year] = bound.flatMap(Gazetteer.YearLong.year)

  private def placeholders(selected: Frag)(using ReadTx): (Vector[SqlText], Vector[(SqlText, Place.Id)]) =
    val rows = sql"""SELECT f.id, nullif(btrim(f.region_name), ''), lower(f.period), coalesce(upper(f.period) - 1, NULL)
                     FROM findings f WHERE f.geom IS NOT NULL AND ${placeholderSql(sql"f")} AND $selected
                     ORDER BY f.id"""
      .query[placeholderRowTuple]
      .rows
      .map(_.map(placeholderRowFromTuple))
      .getOrElse(Vector.empty)
    val phIds = rows.map(_.id)
    val resolved =
      resolveNames(rows.flatMap(row => row.name.map(name => (name, row.lo, row.hi))), Geocode.KindHint.Region)
    val named = rows.flatMap { row =>
      row.name.flatMap(name => resolved.get((name, row.lo, row.hi))).map(row.id -> _)
    }
    (phIds, named)

  private def byPlaceholder(named: Vector[(SqlText, Place.Id)], ids: Option[Vector[Place.Id]], selected: Frag)(using
      WriteTx
  ): Int =
    if named.isEmpty then 0
    else
      val fids = named.map(_._1)
      val rids = named.map(_._2)
      val share = 0.25
      sql"""WITH r AS (SELECT * FROM unnest($fids::text[], $rids::text[]) AS r(fid, rid)),
                 rs AS MATERIALIZED (
                   SELECT rp.id AS rid, rp.geom,
                          CASE WHEN ST_Dimension(rp.geom) = 2 THEN ST_MakeValid(rp.geom) END AS g
                   FROM (SELECT DISTINCT rid FROM r) x JOIN places rp ON rp.id = x.rid
                   WHERE rp.geom IS NOT NULL),
                 cover AS MATERIALIZED (
                   SELECT rs.rid, a.id AS aid FROM rs JOIN places a ON a.geom && rs.geom
                   WHERE ST_Dimension(a.geom) = 2 AND a.id <> rs.rid AND NOT ${importedSql(sql"a")}
                     AND ${selectedPlace(sql"a", ids)}
                     AND CASE WHEN NOT EXISTS (SELECT 1 FROM r JOIN findings f ON f.id = r.fid
                                               WHERE r.rid = rs.rid AND (f.period IS NULL OR f.period && a.period))
                              THEN false
                              WHEN rs.g IS NOT NULL
                              THEN ST_Area(ST_Intersection(ST_MakeValid(ST_ClipByBox2D(a.geom, rs.geom::box2d)), rs.g))
                                   >= $share * ST_Area(rs.g)
                              ELSE ST_Covers(a.geom, ST_PointOnSurface(rs.geom)) END
                   UNION ALL
                   SELECT rs.rid, rp.id FROM rs JOIN places rp ON rp.id = rs.rid
                   WHERE NOT ${importedSql(sql"rp")} AND ${selectedPlace(sql"rp", ids)})
            INSERT INTO finding_places (finding_id, place_id)
            SELECT DISTINCT r.fid, c.aid FROM r JOIN cover c ON c.rid = r.rid
            JOIN findings f ON f.id = r.fid JOIN places a ON a.id = c.aid
            WHERE ${selectedPlace(sql"a", ids)} AND $selected AND (f.period IS NULL OR f.period && a.period)
            ON CONFLICT DO NOTHING""".update.written

  final private case class NamedRow(id: SqlText, name: String, lo: Option[Long], hi: Option[Long])

  private type namedRowTuple = (SqlText, String, Option[Long], Option[Long])
  private def namedRowFromTuple(tuple: namedRowTuple): NamedRow =
    NamedRow(id = tuple._1, name = tuple._2, lo = tuple._3, hi = tuple._4)

  private def byResolution(ids: Option[Vector[Place.Id]], selected: Frag)(using WriteTx): Int =
    val named = sql"""SELECT f.id, btrim(f.region_name), lower(f.period), coalesce(upper(f.period) - 1, NULL)
                      FROM findings f
                      WHERE btrim(coalesce(f.region_name, '')) <> '' AND $selected
                      ORDER BY f.id"""
      .query[namedRowTuple]
      .rows
      .map(_.map(namedRowFromTuple))
      .getOrElse(Vector.empty)
    if named.isEmpty then 0
    else
      val keysOf = named
        .map(_.name)
        .distinct
        .map(n =>
          val name = Geocode.Attempt.Name.lifted(n)
          n -> Geocode
            .attempts(name)
            .flatMap(a => a.key :: a.within.map(w => Geocode.key(Geocode.Attempt.Within.rawOf(w))).toList)
            .distinct
        )
        .toMap
      val allKeys = keysOf.values.flatten.toVector.distinct
      val hits = sql"""SELECT DISTINCT k FROM unnest($allKeys::text[]) AS k
                       WHERE EXISTS (SELECT 1 FROM places p WHERE histmersion_place_key(p.label) = k
                                       AND ${selectedPlace(sql"p", ids)}
                                       AND NOT ${importedSql(sql"p")} AND ${explicitOnlySql(sql"p")})
                          OR EXISTS (SELECT 1 FROM place_names n JOIN places p ON p.id = n.place_id
                                     WHERE histmersion_place_key(n.name) = k
                                       AND ${selectedPlace(sql"p", ids)}
                                       AND NOT ${importedSql(sql"p")} AND ${explicitOnlySql(sql"p")})"""
        .query[Geocode.Key]
        .rows
        .getOrElse(Vector.empty)
        .toSet
      val wanted = named.filter(f => keysOf(f.name).exists(k => hits.contains(k)))
      val places = resolveNames(wanted.map(f => (f.name, f.lo, f.hi)), Geocode.KindHint.Unknown)
      val resolved = wanted.flatMap { f =>
        places.get((f.name, f.lo, f.hi)).map(f.id -> _)
      }
      if resolved.isEmpty then 0
      else
        val fids = resolved.map(_._1)
        val pids = resolved.map(_._2)
        sql"""INSERT INTO finding_places (finding_id, place_id)
              SELECT r.fid, r.pid FROM unnest($fids::text[], $pids::text[]) AS r(fid, pid)
              JOIN findings f ON f.id = r.fid JOIN places p ON p.id = r.pid
              WHERE ${selectedPlace(sql"p", ids)} AND $selected AND NOT ${importedSql(sql"p")} AND ${explicitOnlySql(
            sql"p"
          )}
                AND (f.period IS NULL OR f.period && p.period)
            ON CONFLICT DO NOTHING""".update.written

  override def buildHierarchy(using WriteTx): Either[Problems, Gazetteer.HierarchyResult] =
    for
      polygons <-
        sql"SELECT count(*)::int FROM places WHERE geom IS NOT NULL AND ST_GeometryType(geom) IN ('ST_Polygon', 'ST_MultiPolygon')"
          .query[Int]
          .rows
      points <- sql"SELECT count(*)::int FROM places WHERE geom IS NOT NULL AND ST_GeometryType(geom) = 'ST_Point'"
        .query[Int]
        .rows
    yield
      val inserted = sql"""INSERT INTO place_relations (child_id, parent_id, kind, period)
          SELECT site.id, region.id, 'spatial_containment', region.period
          FROM places site, places region
          WHERE ST_GeometryType(region.geom) IN ('ST_Polygon', 'ST_MultiPolygon')
            AND ST_GeometryType(site.geom) = 'ST_Point'
            AND NOT ${importedSql(sql"site")} AND NOT ${importedSql(sql"region")}
            AND ST_Contains(region.geom, site.geom)
            AND site.id != region.id
          ON CONFLICT (child_id, parent_id, kind) DO NOTHING""".update.written
      stamped()
      Gazetteer.HierarchyResult(
        edgesCreated = count(inserted),
        polygonPlaces = count(polygons.headOption.getOrElse(0)),
        pointPlaces = count(points.headOption.getOrElse(0))
      )

  final private case class CandidateRow(
      id: Place.Id,
      label: Place.Label,
      kind: String,
      byLabel: Boolean,
      nlo: Option[Long],
      nhi: Option[Long],
      dim: Int,
      area: Double,
      shared: Int,
      lon: Double,
      lat: Double,
      tier: Int,
      grid: Boolean
  )

  private type candidateRowTuple = (
      (Place.Id, Place.Label, String, Boolean),
      (Option[Long], Option[Long], Int),
      (Double, Int, Double),
      (Double, Int, Boolean)
  )
  private def candidateRowFromTuple(tuple: candidateRowTuple): CandidateRow =
    CandidateRow(
      id = tuple._1._1,
      label = tuple._1._2,
      kind = tuple._1._3,
      byLabel = tuple._1._4,
      nlo = tuple._2._1,
      nhi = tuple._2._2,
      dim = tuple._2._3,
      area = tuple._3._1,
      shared = tuple._3._2,
      lon = tuple._3._3,
      lat = tuple._4._1,
      tier = tuple._4._2,
      grid = tuple._4._3
    )

  override def geocodeCandidates(key: Geocode.Key, within: Option[Place.Id])(using
      ReadTx
  ): Either[Problems, Vector[Geocode.Candidate]] =
    if Geocode.Key.rawOf(key).isEmpty then Right(Vector.empty)
    else
      val w = within
      sql"""WITH hit AS (
              SELECT id, true AS by_label, NULL::bigint AS nlo, NULL::bigint AS nhi
              FROM places WHERE histmersion_place_key(label) = $key
              UNION ALL
              SELECT place_id, false, lower(period), coalesce(upper(period) - 1, NULL)
              FROM place_names WHERE histmersion_place_key(name) = $key)
            SELECT p.id, p.label, p.kind, bool_or(h.by_label),
                   greatest(lower(p.period), h.nlo), least(coalesce(upper(p.period) - 1, NULL), h.nhi),
                   ST_Dimension(p.geom), ST_Area(p.geom),
                   CASE WHEN ST_Dimension(p.geom) = 0
                        THEN (SELECT count(*)::int FROM places q WHERE q.geom && p.geom AND ST_Equals(q.geom, p.geom))
                        ELSE 1 END,
                   ST_X(ST_PointOnSurface(p.geom)), ST_Y(ST_PointOnSurface(p.geom)),
                   $tierSql,
                   coalesce(p.location_precision = 'grid-cell', false)
            FROM hit h JOIN places p ON p.id = h.id
            WHERE p.geom IS NOT NULL
              AND ($w::text IS NULL
                   OR ST_Intersects(p.geom, (SELECT w2.geom FROM places w2 WHERE w2.id = $w::text)))
            GROUP BY p.id, h.nlo, h.nhi
            ORDER BY p.id, h.nlo NULLS FIRST, h.nhi NULLS FIRST"""
        .query[candidateRowTuple]
        .rows
        .map(_.map(tuple => candidate(candidateRowFromTuple(tuple))))

  override def geocodeCandidatesOf(keys: Set[Geocode.Key])(using
      ReadTx
  ): Either[Problems, Map[Geocode.Key, Vector[Geocode.Candidate]]] =
    val asked = keys.toVector.filter(key => Geocode.Key.rawOf(key).nonEmpty)
    if asked.isEmpty then Right(keys.map(_ -> Vector.empty[Geocode.Candidate]).toMap)
    else
      sql"""WITH wanted AS (SELECT DISTINCT unnest($asked::text[]) AS key),
            hit AS (
              SELECT w.key, p.id, true AS by_label, NULL::bigint AS nlo, NULL::bigint AS nhi
              FROM wanted w JOIN places p ON histmersion_place_key(p.label) = w.key
              UNION ALL
              SELECT w.key, n.place_id, false, lower(n.period), coalesce(upper(n.period) - 1, NULL)
              FROM wanted w JOIN place_names n ON histmersion_place_key(n.name) = w.key)
            SELECT h.key, p.id, p.label, p.kind, bool_or(h.by_label),
                   greatest(lower(p.period), h.nlo), least(coalesce(upper(p.period) - 1, NULL), h.nhi),
                   ST_Dimension(p.geom), ST_Area(p.geom),
                   CASE WHEN ST_Dimension(p.geom) = 0
                        THEN (SELECT count(*)::int FROM places q WHERE q.geom && p.geom AND ST_Equals(q.geom, p.geom))
                        ELSE 1 END,
                   ST_X(ST_PointOnSurface(p.geom)), ST_Y(ST_PointOnSurface(p.geom)),
                   $tierSql,
                   coalesce(p.location_precision = 'grid-cell', false)
            FROM hit h JOIN places p ON p.id = h.id
            WHERE p.geom IS NOT NULL
            GROUP BY h.key, p.id, h.nlo, h.nhi
            ORDER BY h.key, p.id, h.nlo NULLS FIRST, h.nhi NULLS FIRST"""
        .query[(Geocode.Key, candidateRowTuple)]
        .rows
        .map { found =>
          val grouped = found.groupMap(_._1)(row => candidate(candidateRowFromTuple(row._2)))
          keys.map(key => key -> grouped.getOrElse(key, Vector.empty)).toMap
        }

  override def geocodeCandidatesWithin(pairs: Set[(Geocode.Key, Place.Id)])(using
      ReadTx
  ): Either[Problems, Map[(Geocode.Key, Place.Id), Vector[Geocode.Candidate]]] =
    val asked = pairs.toVector.filter(pair => Geocode.Key.rawOf(pair._1).nonEmpty)
    if asked.isEmpty then Right(pairs.map(_ -> Vector.empty[Geocode.Candidate]).toMap)
    else
      val keys = asked.map(_._1)
      val withins = asked.map(_._2)
      sql"""WITH wanted AS (SELECT DISTINCT w.key, w.within FROM unnest($keys::text[], $withins::text[]) AS w(key, within)),
            hit AS (
              SELECT w.key, w.within, p.id, true AS by_label, NULL::bigint AS nlo, NULL::bigint AS nhi
              FROM wanted w JOIN places p ON histmersion_place_key(p.label) = w.key
              UNION ALL
              SELECT w.key, w.within, n.place_id, false, lower(n.period), coalesce(upper(n.period) - 1, NULL)
              FROM wanted w JOIN place_names n ON histmersion_place_key(n.name) = w.key)
            SELECT h.key, h.within, p.id, p.label, p.kind, bool_or(h.by_label),
                   greatest(lower(p.period), h.nlo), least(coalesce(upper(p.period) - 1, NULL), h.nhi),
                   ST_Dimension(p.geom), ST_Area(p.geom),
                   CASE WHEN ST_Dimension(p.geom) = 0
                        THEN (SELECT count(*)::int FROM places q WHERE q.geom && p.geom AND ST_Equals(q.geom, p.geom))
                        ELSE 1 END,
                   ST_X(ST_PointOnSurface(p.geom)), ST_Y(ST_PointOnSurface(p.geom)),
                   $tierSql,
                   coalesce(p.location_precision = 'grid-cell', false)
            FROM hit h JOIN places p ON p.id = h.id
            WHERE p.geom IS NOT NULL
              AND ST_Intersects(p.geom, (SELECT w2.geom FROM places w2 WHERE w2.id = h.within))
            GROUP BY h.key, h.within, p.id, h.nlo, h.nhi
            ORDER BY h.key, h.within, p.id, h.nlo NULLS FIRST, h.nhi NULLS FIRST"""
        .query[((Geocode.Key, Place.Id), candidateRowTuple)]
        .rows
        .map { found =>
          val grouped = found.groupMap(_._1)(row => candidate(candidateRowFromTuple(row._2)))
          pairs.map(pair => pair -> grouped.getOrElse(pair, Vector.empty)).toMap
        }

  private def candidate(row: CandidateRow): Geocode.Candidate =
    Geocode.Candidate(
      id = row.id,
      label = row.label,
      kind = Geocode.Candidate.Kind.lifted(row.kind),
      byLabel = if row.byLabel then Geocode.Candidate.ByLabel.ByLabel else Geocode.Candidate.ByLabel.ByPosition,
      from = row.nlo.flatMap(Gazetteer.YearLong.year),
      to = row.nhi.flatMap(Gazetteer.YearLong.year),
      dimension = Geocode.Candidate.Dimension.lifted(row.dim),
      area = Geocode.Candidate.Area.lifted(row.area),
      shared = Geocode.Approximation.Rough.Places.lifted(row.shared),
      lon = Place.Lon.lifted(row.lon),
      lat = Place.Lat.lifted(row.lat),
      tier = Gazetteer.Rank.lifted(row.tier),
      gridCell = if row.grid then Geocode.Candidate.GridCell.GridCell else Geocode.Candidate.GridCell.Exact
    )

  final private case class TowardRow(lon: Double, lat: Double)

  private type towardRowTuple = (Double, Double)
  private def towardRowFromTuple(tuple: towardRowTuple): TowardRow =
    TowardRow(lon = tuple._1, lat = tuple._2)

  override def geocodeToward(
      placeId: Place.Id,
      box: (Geocode.CompassFraction, Geocode.CompassFraction, Geocode.CompassFraction, Geocode.CompassFraction)
  )(using ReadTx): Either[Problems, Option[(Place.Lon, Place.Lat)]] =
    val (fx0, fy0, fx1, fy1) = box
    sql"""WITH g AS (
            SELECT geom, ST_XMin(geom) AS x0, ST_YMin(geom) AS y0, ST_XMax(geom) AS x1, ST_YMax(geom) AS y1
            FROM places WHERE id = $placeId AND ST_Dimension(geom) = 2
          ), part AS (
            SELECT ST_PointOnSurface(ST_CollectionExtract(ST_Intersection(ST_MakeValid(geom), ST_MakeEnvelope(
              x0 + (x1 - x0) * ${Geocode.CompassFraction.rawOf(fx0)}, y0 + (y1 - y0) * ${Geocode.CompassFraction.rawOf(
        fy0
      )},
              x0 + (x1 - x0) * ${Geocode.CompassFraction.rawOf(fx1)}, y0 + (y1 - y0) * ${Geocode.CompassFraction.rawOf(
        fy1
      )}, 4326)), 3)) AS pt
            FROM g)
          SELECT ST_X(pt), ST_Y(pt) FROM part WHERE pt IS NOT NULL AND NOT ST_IsEmpty(pt)"""
      .query[towardRowTuple]
      .rows
      .map(_.map(towardRowFromTuple))
      .map(_.headOption.map(row => (Place.Lon.lifted(row.lon), Place.Lat.lifted(row.lat))))

  override def replaceLand(geometries: Vector[Gazetteer.GazGeometry.GeoJson.Text])(using
      WriteTx
  ): Either[Problems, Gazetteer.Count] =
    val _ = sql"TRUNCATE land".update.written
    if geometries.nonEmpty then
      val _ = sql"""INSERT INTO land (geom)
              SELECT ST_Subdivide(ST_CollectionExtract(ST_MakeValid(ST_SetSRID(ST_GeomFromGeoJSON(d.g), 4326)), 3), 256)
              FROM unnest($geometries::text[]) AS d(g)""".update.written
      ()
    Right(count(geometries.size))

  override def reclip()(using WriteTx): Either[Problems, Gazetteer.Count] =
    Right(
      count(
        sql"""UPDATE places SET geom_clipped = clip_to_land(geom)
              WHERE kind = 'polity' AND geom IS NOT NULL""".update.written
      )
    )

  override def siteTypesPending(using ReadTx): Either[Problems, Gazetteer.Count] =
    val target = Reference.Kind.Place.wire
    sql"""SELECT count(*)::int FROM places p
          WHERE p.import_source = 'wikidata' AND p.id ~ '^wikidata_q[1-9][0-9]*$$' AND p.site_type_checked_at IS NULL
            AND (EXISTS (SELECT 1 FROM finding_places fp WHERE fp.place_id = p.id)
                 OR EXISTS (SELECT 1 FROM media_links m WHERE m.target_type = $target AND m.target_id = p.id))"""
      .query[Int]
      .rows
      .map(os => count(os.headOption.getOrElse(0)))

  override def seedVersion(name: GazetteerService.SeedName)(using
      ReadTx
  ): Either[Problems, Option[GazetteerService.SeedVersion]] =
    sql"SELECT version FROM seed_versions WHERE name = ${GazetteerService.SeedName.rawOf(name)}"
      .query[Int]
      .rows
      .map(_.headOption.map(v => GazetteerService.SeedVersion.lifted(v)))

  override def setSeedVersion(name: GazetteerService.SeedName, version: GazetteerService.SeedVersion)(using
      WriteTx
  ): Either[Problems, Unit] =
    val n = GazetteerService.SeedName.rawOf(name)
    val v = GazetteerService.SeedVersion.rawOf(version)
    val _ =
      sql"""INSERT INTO seed_versions (name, version) VALUES ($n, $v)
            ON CONFLICT (name) DO UPDATE SET version = EXCLUDED.version, applied_at = now()""".update.written
    Right(())

object PostgresGazetteerRepository:
  private[catalogue] def tierSql(alias: Frag): Frag =
    sql"CASE WHEN $alias.import_source IS NULL THEN 0 WHEN $alias.import_source LIKE 'lpf:%' THEN 1 WHEN $alias.import_source = 'wikidata' THEN 2 WHEN $alias.import_source = 'tgn' THEN 3 WHEN $alias.import_source = 'geonames' THEN 4 ELSE 5 END"

  private[catalogue] def importedSql(alias: Frag): Frag =
    sql"coalesce($alias.import_source, '') IN ('wikidata', 'geonames', 'tgn')"

  private[catalogue] def explicitOnlySql(alias: Frag): Frag =
    sql"coalesce(ST_Dimension($alias.geom) = 0 AND (coalesce($alias.kind, '') NOT IN ('site', 'feature') OR coalesce($alias.location_precision = 'grid-cell', false)), false)"

  private[gazetteer] def placeholderSql(f: Frag): Frag =
    sql"(CASE WHEN $f.geom IS NULL OR GeometryType($f.geom) <> 'POINT' THEN false WHEN histmersion_grid_centre(ST_X($f.geom), ST_Y($f.geom)) THEN true ELSE EXISTS (SELECT 1 FROM places q WHERE ST_PointOnSurface(q.geom) && ST_Expand($f.geom, 1e-6) AND ST_Dimension(q.geom) > 0 AND q.kind <> 'site' AND NOT ${importedSql(sql"q")} AND ST_DWithin(ST_PointOnSurface(q.geom), $f.geom, 1e-6)) OR EXISTS (SELECT 1 FROM places q WHERE q.geom && ST_Expand($f.geom, 1e-6) AND NOT ${importedSql(sql"q")} AND ${explicitOnlySql(sql"q")} AND ST_DWithin(q.geom, $f.geom, 1e-6)) END)"
