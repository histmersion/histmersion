package com.histmersion
package domain.catalogue.places

import domain.catalogue.gazetteer.{Geocode, PostgresGazetteerRepository}
import domain.catalogue.places.stored.*
import domain.kernel.database.ReadTx
import domain.kernel.problem.Problems
import domain.kernel.time.Year
import kernel.boundary.db.NewtypeDb.given
import kernel.boundary.db.TextArrayDb.given
import util.database.Sql.rows
import util.database.stored.StoredCreator

import com.augustnagro.magnum.{sql, Frag}
import io.scalaland.chimney.dsl.*

private[places] object PlaceQueries:
  import PostgresPlaceRepository.*

  private[places] def summary(row: SummaryRow): Place.Summary =
    Place.Summary(
      id = row.id,
      label = row.label,
      kind = row.kind,
      periodStart = row.periodStart,
      periodEnd = row.periodEnd,
      source = row.source,
      names = Place.Summary.Names.lifted(row.names),
      contested = if row.contested then Place.Contested.Contested else Place.Contested.Settled,
      dating = datingOf(row.dating),
      importSource = row.importSource
    )

  def search(asked: Place.Search, modernFrom: Year, candidates: Place.Search.Candidates)(using
      ReadTx
  ): Either[Problems, Vector[Place.Hit]] =
    val text = asked.text.map(t => Place.Search.Text.rawOf(t).trim).filter(_.nonEmpty)
    val cont = text.map(contains).getOrElse("%")
    val pre = text.map(startsWith).getOrElse("%")
    val exact = text
    val long = text.filter(_.length >= 3)
    val short = text.filter(_.length < 3).map(Geocode.key)
    val keyed = long.map(Geocode.key)
    val n = asked.limit.map(l => Place.Search.Limit.rawOf(l)).getOrElse(Int.MaxValue).max(1)
    val stage = Place.Search.Candidates.rawOf(candidates)
    val named = sql"(${asked.asOf}::bigint IS NULL OR period @> ${asked.asOf}::bigint)"
    val pm =
      if asked.asOf.exists(a => Ordering[Year].lt(a, modernFrom)) then
        sql" AND NOT (${importedSql(sql"p")} AND ${modernSql(sql"p")})"
      else sql""
    val ranked =
      sql"""WITH ${windowCte(asked.asOf.map(y => (y, y)), modernFrom)}, early AS MATERIALIZED (
              SELECT place_id AS id FROM place_names WHERE $long::text IS NOT NULL AND lower(name) = lower($long::text)
                AND $named
              UNION
              SELECT p.id FROM places p WHERE $keyed::text IS NOT NULL AND histmersion_place_key(p.label) = $keyed::text
              UNION
              SELECT p.id FROM places p WHERE $long::text IS NOT NULL AND $curatedSql
                AND p.label ILIKE $cont ESCAPE '\\'
              UNION
              (SELECT place_id FROM place_names WHERE $long::text IS NOT NULL AND lower(name) LIKE lower($pre) ESCAPE '\\'
                 AND $named
               ORDER BY lower(name), place_id LIMIT $stage)
              UNION
              SELECT p.id FROM places p WHERE $short::text IS NOT NULL AND histmersion_place_key(p.label) = $short::text$pm
              UNION
              SELECT place_id FROM place_names WHERE $short::text IS NOT NULL AND histmersion_place_key(name) = $short::text
            ), late AS MATERIALIZED (
              SELECT DISTINCT place_id AS id FROM place_names
              WHERE $long::text IS NOT NULL AND (SELECT count(*) FROM early) < $n
                AND name ILIKE $cont ESCAPE '\\' AND $named
              ORDER BY place_id LIMIT $stage
            ), cand AS MATERIALIZED (SELECT id FROM early UNION SELECT id FROM late)
            SELECT p.id FROM places p
            LEFT JOIN LATERAL (
              SELECT count(*)::int AS n FROM finding_places fp WHERE fp.place_id = p.id
            ) fc ON true
            WHERE ($text::text IS NULL OR p.id = ANY(ARRAY(SELECT id FROM cand)))$pm
              AND ${inTimeSql(sql"p", asked.asOf.map(y => (y, y)), None, modernFrom)}
            ORDER BY (lower(p.label) = lower($exact)) DESC,
                     (p.label ILIKE $pre ESCAPE '\\') DESC,
                     ${PostgresGazetteerRepository.tierSql(sql"p")},
                     fc.n DESC, length(p.label), p.id
            LIMIT $n"""
        .query[Place.Id]
        .rows
    ranked.flatMap { ids =>
      if ids.isEmpty then Right(Vector.empty)
      else
        val rows =
          sql"""WITH shown AS MATERIALIZED (
                  SELECT n.place_id, n.name FROM place_names n
                  WHERE n.place_id = ANY($ids::text[])
                    AND (${asked.asOf}::bigint IS NULL OR n.period @> ${asked.asOf}::bigint)
                ), listed AS (
                  SELECT s.place_id, string_agg(DISTINCT s.name, ', ' ORDER BY s.name) AS names
                  FROM shown s GROUP BY s.place_id
                ), matched AS (
                  SELECT DISTINCT ON (s.place_id) s.place_id, s.name FROM shown s
                  WHERE s.name ILIKE $cont ESCAPE '\\'
                  ORDER BY s.place_id, (lower(s.name) = lower($exact)) DESC, length(s.name), s.name
                )
                SELECT p.id, p.label, p.kind, $startCol, $endCol, p.source,
                       coalesce(l.names, ''), m.name,
                       (SELECT count(*)::int FROM finding_places fp WHERE fp.place_id = p.id),
                       $contestedCol, $datingCol, p.import_source
                FROM places p
                LEFT JOIN listed l ON l.place_id = p.id
                LEFT JOIN matched m ON m.place_id = p.id
                WHERE p.id = ANY($ids::text[])"""
            .query[HitRow.Tuple]
            .rows
            .map(_.map(HitRow.fromTuple))
        rows.map { found =>
          val at = found.map(h => h._1 -> h).toMap
          ids.flatMap(id => at.get(id).map(hit))
        }
    }

  private def hit(row: HitRow): Place.Hit =
    Place.Hit(
      summary = summary(row.summary),
      matchedName = row.matched.map(m => Place.Hit.MatchedName.lifted(m)),
      findings = Place.Hit.Findings.lifted(row.findings)
    )

  private def unionKey(id: Place.Id, asOf: Option[Year])(using ReadTx): Either[Problems, Option[ShapeCache.Key]] =
    sql"SELECT geom IS NULL FROM places WHERE id = $id".query[Boolean].rows.flatMap { found =>
      if !found.contains(true) then Right(None)
      else
        sql"SELECT coalesce(sum(weight), 0)::bigint FROM map_changes WHERE grp = 'places'"
          .query[ShapeCache.Version]
          .rows
          .map(_.headOption.map(version => ShapeCache.Key(id, asOf, version)))
    }

  def get(id: Place.Id, asOf: Option[Year], modernFrom: Year, shapes: ShapeCache)(using
      ReadTx
  ): Either[Problems, Option[Place.Entry]] =
    unionKey(id, asOf).flatMap { key =>
      val cached = key.flatMap(shapes.get)
      entry(id, asOf, modernFrom, cached).map { found =>
        key
          .filter(_ => cached.isEmpty)
          .foreach(chosen =>
            found.foreach(entry => shapes.put(chosen, ShapeCache.Shape(entry.geometry, entry.hasBoundary)))
          )
        found
      }
    }

  private def entry(id: Place.Id, asOf: Option[Year], modernFrom: Year, cached: Option[ShapeCache.Shape])(using
      ReadTx
  ): Either[Problems, Option[Place.Entry]] =
    val (shaped, geometry, bounded, from) = cached match
      case Some(shape) =>
        (
          sql"",
          sql"${shape.geometry}::text",
          sql"${shape.bounded == Place.HasBoundary.Bounded}",
          sql"FROM places p WHERE p.id = $id"
        )
      case None =>
        (
          sql"""WITH g AS MATERIALIZED (
                  SELECT COALESCE(p.geom, (
                    SELECT ST_Union(c.geom) FROM place_relations r JOIN places c ON c.id = r.child_id
                    WHERE r.parent_id = p.id AND c.geom IS NOT NULL
                      AND ($asOf::bigint IS NULL OR r.period @> $asOf::bigint))) AS shape
                  FROM places p WHERE p.id = $id) """,
          sql"ST_AsGeoJSON(g.shape)",
          sql"coalesce(ST_Dimension(g.shape) = 2, false)",
          sql"FROM places p, g WHERE p.id = $id"
        )
    val head =
      sql"""${shaped}SELECT $summaryCols,
                   $geometry,
                   (SELECT count(*)::int FROM finding_places fp WHERE fp.place_id = p.id),
                   $bounded,
                   ${timeBasisSql(sql"p")}, p.location_precision,
                   p.creator::text,
                   to_char(p.created_at AT TIME ZONE 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS"Z"')
            $from"""
        .query[EntryHeadRow.Tuple]
        .rows
        .map(_.map(EntryHeadRow.fromTuple))
        .map(_.headOption)
    head.flatMap {
      case None      => Right(None)
      case Some(row) =>
        for
          fps <- footprints(id, asOf)
          lks <- links(id)
          tps <- types(id, asOf)
          parents <- parentsOf(id, asOf)
          kids <- children(id, asOf, modernFrom)
          descriptions <- descriptionsOf(id)
          record <- recordOf(id)
          siteType <- sql"SELECT site_type FROM places WHERE id = $id"
            .query[Option[Place.Entry.SiteType]]
            .rows
            .map(_.headOption.flatten)
        yield Some(
          Place.Entry(
            place = summary(row.summary),
            geometry = row.geometry.map(g => Place.Geometry.lifted(g)),
            parents = parents,
            children = kids,
            findings = Place.Hit.Findings.lifted(row.findings),
            asOf = asOf,
            contested = if row.contested then Place.Contested.Contested else Place.Contested.Settled,
            footprints = fps,
            links = lks,
            types = tps,
            counts = None,
            hasBoundary = if row.hasBoundary then Place.HasBoundary.Bounded else Place.HasBoundary.Unbounded,
            descriptions = descriptions,
            timeBasis = Place.Entry.TimeBasis.parse(row.timeBasis).getOrElse(Place.Entry.TimeBasis.Dated),
            locationPrecision =
              if row.locationPrecision.contains("grid-cell") then Place.Entry.LocationPrecision.GridCell
              else Place.Entry.LocationPrecision.Stated,
            siteType = siteType,
            record = record,
            creator = row.creator.flatMap(StoredCreator.read(_)),
            createdAt = row.createdAt.map(v => Place.Entry.CreatedAt.lifted(v))
          )
        )
    }

  private def parentsOf(id: Place.Id, asOf: Option[Year])(using ReadTx): Either[Problems, Vector[Place.Summary]] =
    sql"""SELECT $summaryCols FROM place_relations r JOIN places p ON p.id = r.parent_id
          WHERE r.child_id = $id
            AND ($asOf::bigint IS NULL OR r.period @> $asOf::bigint)
            AND ($asOf::bigint IS NULL OR p.period @> $asOf::bigint)
          ORDER BY p.label, p.id"""
      .query[SummaryRow.Tuple]
      .rows
      .map(_.map(SummaryRow.fromTuple))
      .map(_.map(summary))

  def children(id: Place.Id, asOf: Option[Year], modernFrom: Year)(using
      ReadTx
  ): Either[Problems, Vector[Place.Summary]] =
    sql"""WITH ${windowCte(asOf.map(y => (y, y)), modernFrom)}
          SELECT $summaryCols FROM place_relations r JOIN places p ON p.id = r.child_id
          WHERE r.parent_id = $id AND NOT ${importedSql(sql"p")}
            AND ($asOf::bigint IS NULL OR r.period @> $asOf::bigint)
            AND ${inTimeSql(sql"p", asOf.map(y => (y, y)), None, modernFrom)}
          ORDER BY p.label, p.id"""
      .query[SummaryRow.Tuple]
      .rows
      .map(_.map(SummaryRow.fromTuple))
      .map(_.map(summary))

  def tree(id: Place.Id, asOf: Option[Year], depth: Option[PlaceService.DepthLimit], modernFrom: Year)(using
      ReadTx
  ): Either[Problems, Vector[Place.TreeRow]] =
    val maxDepth = depth.map(d => PlaceService.DepthLimit.rawOf(d)).filter(_ > 0).getOrElse(1)
    sql"""WITH RECURSIVE ${windowCte(asOf.map(y => (y, y)), modernFrom)}, edges AS (
            SELECT r.child_id, r.parent_id FROM place_relations r
            WHERE $asOf::bigint IS NULL OR r.period @> $asOf::bigint
          ), roots AS (
            SELECT p.id FROM places p
            WHERE p.id = $id
          ), tree AS (
            SELECT p.id, 0 AS depth, ARRAY[lower(p.label), p.id] AS path,
                   ARRAY[p.id] AS visited
            FROM roots r JOIN places p ON p.id = r.id
            WHERE ${inTimeSql(sql"p", asOf.map(y => (y, y)), None, modernFrom)}
            UNION ALL
            SELECT c.id, t.depth + 1, t.path || lower(c.label) || c.id, t.visited || c.id
            FROM tree t JOIN edges e ON e.parent_id = t.id JOIN places c ON c.id = e.child_id
            WHERE t.depth + 1 <= $maxDepth AND NOT ${importedSql(sql"c")}
              AND NOT (c.id = ANY(t.visited))
              AND ${inTimeSql(sql"c", asOf.map(y => (y, y)), None, modernFrom)}
          )
          SELECT t.id, p.label, p.kind, t.depth,
                 (SELECT count(*)::int FROM finding_places fp WHERE fp.place_id = t.id),
                 $contestedCol
          FROM tree t JOIN places p ON p.id = t.id
          ORDER BY t.path, t.depth"""
      .query[TreeRow.Tuple]
      .rows
      .map(_.map(TreeRow.fromTuple))
      .map(
        _.map(row =>
          Place.TreeRow(
            id = row.id,
            label = row.label,
            kind = row.kind,
            depth = Place.TreeRow.Depth.lifted(row.depth),
            findings = Place.Hit.Findings.lifted(row.findings),
            contested = if row.contested then Place.Contested.Contested else Place.Contested.Settled
          )
        )
      )

  def counts(id: Place.Id)(using ReadTx): Either[Problems, Place.Entry.Counts] =
    sql"""WITH RECURSIVE descendants(id) AS (
                SELECT $id
                UNION
                SELECT r.child_id FROM place_relations r JOIN descendants d ON r.parent_id = d.id
                JOIN places c ON c.id = r.child_id
                WHERE NOT ${importedSql(sql"c")}
              ), ids AS MATERIALIZED (
                SELECT DISTINCT fp.finding_id FROM descendants d
                JOIN finding_places fp ON fp.place_id = d.id
              ), matched AS MATERIALIZED (
                SELECT f.id, f.citekey FROM ids
                JOIN findings f ON f.id = ids.finding_id
                JOIN sources s ON s.citekey = f.citekey
              ), source_keys AS MATERIALIZED (
                SELECT DISTINCT citekey FROM matched
              )
              SELECT
                (SELECT count(*)::int FROM source_keys),
                (SELECT count(*)::int FROM matched),
                (SELECT count(*)::int FROM articles a WHERE EXISTS (
                  SELECT 1 FROM article_links al JOIN source_keys s ON s.citekey = al.target
                  WHERE al.src_slug = a.slug AND al.target_kind = 'source')),
                (SELECT count(*)::int FROM (
                  SELECT e.id FROM events e JOIN source_keys s ON s.citekey = e.citekey
                  UNION
                  SELECT e.id FROM attestations ea JOIN source_keys s ON s.citekey = ea.citekey
                  JOIN events e ON e.id = ea.target_id WHERE ea.target_type = 'event'
                ) found_events)"""
      .query[CountsRow.Tuple]
      .rows
      .map(_.map(CountsRow.fromTuple))
      .map(_.headOption.getOrElse(CountsRow(sources = 0, findings = 0, articles = 0, events = 0)))
      .map { counted =>
        val CountsRow(sources, findings, articles, events) = counted
        Place.Entry.Counts(
          findings = Place.Hit.Findings.lifted(findings),
          events = Place.Entry.Counts.Events.lifted(events),
          articles = Place.Entry.Counts.Articles.lifted(articles),
          sources = Place.Entry.Counts.Sources.lifted(sources)
        )
      }

  def footprints(id: Place.Id, asOf: Option[Year])(using ReadTx): Either[Problems, Vector[Place.Footprint]] =
    sql"""SELECT f.id, f.place_id, f.role, lower(f.period), upper(f.period) - 1,
                 f.certainty, f.accuracy_m, f.citekey, ST_AsGeoJSON(f.geom)
          FROM place_footprints f
          WHERE f.place_id = $id
            AND ($asOf::bigint IS NULL OR f.period @> $asOf::bigint)
          ORDER BY f.role, lower(f.period), f.id"""
      .query[FootprintRow.Tuple]
      .rows
      .map(_.map(FootprintRow.fromTuple))
      .map(
        _.map(row =>
          Place.Footprint(
            id = Place.Footprint.Id.lifted(row.id),
            placeId = row.placeId,
            role = Place.Footprint.Role.lifted(row.role),
            geometry = row.geometry.map(g => Place.Geometry.lifted(g)),
            period = Place.Period(start = row.periodStart, end = row.periodEnd),
            certainty = row.certainty.map(c => Place.Footprint.Certainty.lifted(c)),
            accuracyM = row.accuracyM.map(a => Place.Footprint.AccuracyM.lifted(a)),
            citekey = row.citekey.map(c => Place.Footprint.Citekey.lifted(c))
          )
        )
      )

  private def types(id: Place.Id, asOf: Option[Year])(using ReadTx): Either[Problems, Vector[Place.Type]] =
    sql"""SELECT place_id, type_label, lower(period), upper(period) - 1, citekey
          FROM place_types
          WHERE place_id = $id
            AND ($asOf::bigint IS NULL OR period @> $asOf::bigint)
          ORDER BY type_label"""
      .query[TypeRow.Tuple]
      .rows
      .map(_.map(TypeRow.fromTuple))
      .map(
        _.map(row =>
          Place.Type(
            placeId = row.placeId,
            typeLabel = Place.Type.TypeLabel.lifted(row.typeLabel),
            period = Place.Period(start = row.periodStart, end = row.periodEnd),
            citekey = row.citekey.map(c => Place.Footprint.Citekey.lifted(c))
          )
        )
      )

  def links(id: Place.Id)(using ReadTx): Either[Problems, Vector[Place.Link]] =
    sql"""SELECT place_id, scheme, external_id, relation, import_source, import_ref, import_version FROM place_links
          WHERE place_id = $id ORDER BY scheme, external_id"""
      .query[LinkRow.Tuple]
      .rows
      .map(_.map(LinkRow.fromTuple))
      .map(_.map(_.transformInto[Place.Link]))

  def manualNames(id: Option[Place.Id])(using ReadTx): Either[Problems, Vector[ManualName]] =
    sql"""SELECT n.place_id, p.label, n.name, n.lang FROM place_names n JOIN places p ON p.id = n.place_id
          WHERE n.manual AND ($id::text IS NULL OR n.place_id = $id::text)
          ORDER BY n.place_id, n.name, n.lang, n.import_source, n.import_ref"""
      .query[ManualNameRow.Tuple]
      .rows
      .map(_.map(ManualNameRow.fromTuple))
      .map(
        _.map(row =>
          ManualName(
            placeId = row.placeId,
            label = row.label,
            name = Place.Name.Value.lifted(row.name),
            lang = row.lang.lang
          )
        )
      )

  def overrides(id: Option[Place.Id])(using ReadTx): Either[Problems, Vector[OverrideView]] =
    sql"""SELECT o.place_id, p.label, o.kind,
                 lower(o.period), upper(o.period) - 1,
                 o.period IS NOT NULL, o.reason, o.source_kind,
                 CASE WHEN o.source_start_unknown THEN NULL ELSE lower(o.source_period) END,
                 upper(o.source_period) - 1,
                 to_char(o.updated_at AT TIME ZONE 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS"Z"'),
                 ST_Y(o.point), ST_X(o.point),
                 CASE WHEN GeometryType(o.source_geom) = 'POINT' THEN ST_Y(o.source_geom) END,
                 CASE WHEN GeometryType(o.source_geom) = 'POINT' THEN ST_X(o.source_geom) END
          FROM place_overrides o JOIN places p ON p.id = o.place_id
          WHERE $id::text IS NULL OR o.place_id = $id::text
          ORDER BY o.place_id"""
      .query[OverrideRow.Tuple]
      .rows
      .map(_.map(OverrideRow.fromTuple))
      .map(
        _.map(row =>
          OverrideView(
            placeId = row.placeId,
            label = row.label,
            kind = row.kind.map(k => Place.Kind.lifted(k)),
            period =
              if row.periodStart.isEmpty && row.periodEnd.isEmpty && !row.periodSet then None
              else Some(Place.Period(start = row.periodStart, end = row.periodEnd)),
            periodSet = OverrideView.PeriodSet.lifted(row.periodSet),
            reason = row.reason.map(r => Place.Override.Reason.lifted(r)),
            sourceKind = Place.Kind.lifted(row.sourceKind),
            sourcePeriod = Place.Period(start = row.sourcePeriodStart, end = row.sourcePeriodEnd),
            lat = row.lat.map(v => Place.Lat.lifted(v)),
            lon = row.lon.map(v => Place.Lon.lifted(v)),
            sourceLat = row.sourceLat.map(v => Place.Lat.lifted(v)),
            sourceLon = row.sourceLon.map(v => Place.Lon.lifted(v)),
            updatedAt = OverrideView.UpdatedAt.lifted(row.updatedAt)
          )
        )
      )

  private def descriptionsOf(id: Place.Id)(using ReadTx): Either[Problems, Vector[Place.Description]] =
    sql"""SELECT text, lang, import_source, import_ref, import_version FROM place_descriptions WHERE place_id = $id
          ORDER BY (NULLIF(lang, '') IS NOT DISTINCT FROM 'en') DESC, NULLIF(lang, '') COLLATE "C" ASC NULLS LAST,
                   CASE WHEN import_source LIKE 'lpf:%' THEN 1 WHEN import_source = 'wikidata' THEN 2
                        WHEN import_source = 'tgn' THEN 3 ELSE 4 END,
                   import_ref COLLATE "C", import_source COLLATE "C""""
      .query[DescriptionRow.Tuple]
      .rows
      .map(_.map(DescriptionRow.fromTuple))
      .map(
        _.map(row =>
          Place.Description(
            placeId = id,
            lang = row.lang.lang,
            text = Place.Description.Text.lifted(row.text),
            importSource = Place.Name.ImportSource.lifted(row.importSource),
            importRef = Place.Name.ImportRef.lifted(row.importRef),
            importVersion = row.importVersion.map(v => Place.Name.ImportVersion.lifted(v))
          )
        )
      )

  private def recordOf(id: Place.Id)(using ReadTx): Either[Problems, Place.Record] =
    val dateSource =
      sql"SELECT properties->>'date_source' FROM places WHERE id = $id"
        .query[Option[String]]
        .rows
        .map(_.headOption.flatten)
    val periods =
      sql"""SELECT coalesce(x->>'label', x->>'id') FROM places p,
            jsonb_array_elements(CASE WHEN jsonb_typeof(p.properties->'periods') = 'array' THEN p.properties->'periods' ELSE '[]'::jsonb END) x
            WHERE p.id = $id AND jsonb_typeof(x) = 'object'"""
        .query[Option[String]]
        .rows
        .map(_.flatten)
    val designations =
      sql"""SELECT x->>'id', x->>'label', x->>'start', x->>'end' FROM places p,
            jsonb_array_elements(CASE WHEN jsonb_typeof(p.properties->'heritage') = 'array' THEN p.properties->'heritage' ELSE '[]'::jsonb END) x
            WHERE p.id = $id AND jsonb_typeof(x) = 'object' AND x->>'id' IS NOT NULL"""
        .query[(String, Option[String], Option[String], Option[String])]
        .rows
        .map(_.map { case (did, label, start, end) =>
          Place.Record.Designation(
            id = Place.Record.Designation.Id.lifted(did),
            label = label.map(l => Place.Record.Designation.Label.lifted(l)),
            start = start.map(s => Place.Record.Designation.Start.lifted(s)),
            end = end.map(e => Place.Record.Designation.End.lifted(e))
          )
        })
    val registers =
      sql"""SELECT r.key, v FROM places p,
            jsonb_each(CASE WHEN jsonb_typeof(p.properties->'registers') = 'object' THEN p.properties->'registers' ELSE '{}'::jsonb END) r,
            jsonb_array_elements_text(CASE WHEN jsonb_typeof(r.value) = 'array' THEN r.value ELSE jsonb_build_array(r.value) END) v
            WHERE p.id = $id ORDER BY r.key, v"""
        .query[RegisterRow.Tuple]
        .rows
        .map(_.map(RegisterRow.fromTuple))
        .map(
          _.map(row =>
            Place.Record.Register(
              key = Place.Record.Register.Key.lifted(row.key),
              value = Place.Record.Register.Value.lifted(row.value)
            )
          )
        )
    for
      ds <- dateSource
      ps <- periods
      ds2 <- designations
      rs <- registers
    yield Place.Record(
      dateSource = ds.map(d => Place.Record.DateSource.lifted(d)),
      designations = ds2,
      periods =
        ps.map(p => Place.Record.Period(label = Some(Place.Record.Period.Label.lifted(p)), start = None, end = None)),
      registers = rs
    )

  def geo(asked: Place.Geo, modernFrom: Year)(using ReadTx): Either[Problems, PlaceService.GeoJson] =
    PlaceGeoQueries.geo(asked, modernFrom)

  def aliasOf(id: Place.Id)(using ReadTx): Option[Place.Id] =
    sql"""SELECT a.place_id FROM place_aliases a
          WHERE a.alias = $id AND NOT EXISTS (SELECT 1 FROM places p WHERE p.id = a.alias)"""
      .query[Place.Id]
      .rows
      .toOption
      .flatMap(_.headOption)
