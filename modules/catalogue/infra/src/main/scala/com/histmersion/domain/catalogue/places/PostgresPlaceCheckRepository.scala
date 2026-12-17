package com.histmersion
package domain.catalogue.places

import domain.catalogue.gazetteer.{FindingCheck, Gazetteer, GazetteerService, PostgresGazetteerRepository}
import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import domain.kernel.time.Year
import kernel.boundary.db.NewtypeDb.given
import kernel.boundary.db.TextArrayDb.given
import util.database.Sql.{rows, written}
import util.identity.Record

import com.augustnagro.magnum.{sql, Frag}

final class PostgresPlaceCheckRepository extends PlaceCheckService.Repository:
  private type EvidenceRow =
    ((Place.Id, Place.Label, Place.Kind, Option[String]), (Option[String], Option[Long], Option[Long]))

  private type ItemRow =
    ((Place.Id, PlaceReview.LinkedItem.Ref, Option[PlaceReview.LinkedItem.ItemClass]), (Option[Long], Option[Long]))

  private type RelocationRow =
    ((Place.Id, Place.Label, Place.Lon, Place.Lat), (GridRelocation.Ref, Place.Lon, Place.Lat))

  private type GroupRow = ((PointAreas.Source, Place.Kind, Boolean), (Boolean, Boolean, Int))

  private type ListedRow =
    ((Place.Id, Place.Label, PointAreas.Source, Place.Kind), (Boolean, Boolean, Boolean), (Int, Int, Int))

  private def year(raw: Option[Long]): Option[Year] = raw.flatMap(value => Year.fromLong(value).toOption)

  private def split(text: Option[String]): Vector[String] =
    text.toVector.flatMap(_.split(",").toVector).map(_.trim).filter(_.nonEmpty)

  private def sources: Vector[PointAreas.Source] =
    Gazetteer.PointAreaSources.map(key => PointAreas.Source.lift.carried(key))

  private def areaSql(alias: Frag, kinds: Vector[Place.Kind]): Frag =
    sql"""$alias.import_source = ANY($sources::text[]) AND $alias.kind = ANY($kinds::text[])
          AND ($alias.geom IS NULL OR ST_Dimension($alias.geom) = 0)"""

  private def unpinnedSql(alias: Frag): Frag =
    sql"""NOT EXISTS (SELECT 1 FROM attestations t WHERE t.target_type = 'place' AND t.target_id = $alias.id)
          AND NOT EXISTS (SELECT 1 FROM asset_links t WHERE t.target_type = 'place' AND t.target_id = $alias.id)
          AND NOT EXISTS (SELECT 1 FROM place_overrides o WHERE o.place_id = $alias.id)"""

  private def reviewedSql: Frag =
    val types = (PlaceReview.polityTypes ++ PlaceReview.peopleTypes).toVector.sortBy(PlaceReview.FeatureType.rawOf)
    sql"""p.import_source IS NULL AND NOT EXISTS (SELECT 1 FROM place_overrides o WHERE o.place_id = p.id)
          AND ((ST_Dimension(p.geom) = 0 AND p.kind NOT IN ('site', 'feature'))
               OR (ST_Dimension(p.geom) = 0 AND p.kind = 'site'
                   AND string_to_array(p.properties->>'feature_types', ',') && $types::text[])
               OR p.label ~* '^withdrawn')"""

  def evidence(using ReadTx): Either[Problems, Vector[(PlaceReview.Evidence, Vector[PlaceReview.Candidate])]] =
    for
      rows <- sql"""SELECT p.id, p.label, p.kind, p.properties->>'feature_types', p.properties->>'time_periods',
                           CASE WHEN p.start_unknown THEN NULL ELSE lower(p.period) END, upper(p.period) - 1
                    FROM places p WHERE $reviewedSql ORDER BY p.id COLLATE "C"""".query[EvidenceRow].rows
      ids = rows.map(_._1._1)
      items <- sql"""SELECT place_id, scheme || ':' || external_id, item_class,
                            lower(item_period), upper(item_period) - 1
                     FROM place_links WHERE place_id = ANY($ids::text[]) AND item_class IS NOT NULL
                     ORDER BY place_id COLLATE "C", scheme COLLATE "C", external_id COLLATE "C"""".query[ItemRow].rows
      described <- sql"""SELECT place_id, text FROM place_descriptions
                         WHERE place_id = ANY($ids::text[]) AND lang = 'en'
                         ORDER BY place_id COLLATE "C", import_source COLLATE "C", import_ref COLLATE "C""""
        .query[(Place.Id, PlaceReview.Description)]
        .rows
      found <- rows.foldLeft[Either[Problems, Vector[(PlaceReview.Evidence, Vector[PlaceReview.Candidate])]]](
        Right(Vector.empty)
      ) { (done, row) =>
        val ((id, label, kind, types), (periods, start, end)) = row
        val evidence = PlaceReview.Evidence(
          id = id,
          label = label,
          kind = kind,
          featureTypes = split(types).map(PlaceReview.FeatureType.lifted),
          timePeriods = split(periods).map(PlaceReview.TimePeriod.lifted),
          start = year(start),
          end = year(end),
          items = items
            .filter(_._1._1 == id)
            .map { case ((_, ref, itemClass), (from, to)) =>
              PlaceReview.LinkedItem(
                ref,
                itemClass,
                for
                  a <- year(from)
                  b <- year(to)
                  period <- PlaceReview.span(start = a, end = b)
                yield period
              )
            },
          descriptions = described.filter(_._1 == id).map(_._2)
        )
        done.flatMap(listed => candidates(label).map(found => listed :+ (evidence -> found)))
      }
    yield found

  private def candidates(label: Place.Label)(using ReadTx): Either[Problems, Vector[PlaceReview.Candidate]] =
    PlaceReview.duplicateOf(label).fold(Right(Vector.empty)) { name =>
      val keys = PlaceReview.duplicateKeys(name)
      sql"""SELECT id, label, kind FROM places
            WHERE import_source IS NULL AND histmersion_place_key(label) = ANY($keys::text[])
              AND label !~* '^withdrawn'
            ORDER BY id COLLATE "C""""
        .query[(Place.Id, Place.Label, Place.Kind)]
        .rows
        .map(_.map { (id, found, kind) =>
          PlaceReview.Candidate(id, found, kind)
        })
    }

  def reclassified(proposals: Vector[PlaceReview.Proposal], tolerance: GazetteerService.ToleranceKm)(using
      WriteTx
  ): Either[Problems, PlaceCheckService.Reclassified] =
    val changed = proposals.flatMap {
      case PlaceReview.Proposal.Reclassify(id, _, from, to, period, _, _) =>
        val lo = period.flatMap(_.start)
        val hi = period.flatMap(_.end)
        val range = sql"int8range($lo::bigint, CASE WHEN $hi::bigint IS NULL THEN NULL ELSE $hi::bigint + 1 END, '[)')"
        val written =
          if period.isEmpty then sql"UPDATE places SET kind = $to WHERE id = $id AND kind = $from".update.written
          else sql"""UPDATE places SET kind = $to, period = $range, start_unknown = false
                  WHERE id = $id AND kind = $from""".update.written
        Option.when(written > 0)((id, false))
      case PlaceReview.Proposal.Merge(id, _, into, _, _, _) => Option.when(merged(from = id, into = into))((into, true))
      case PlaceReview.Proposal.Review(_, _, _, _)          => None
    }
    PostgresGazetteerRepository()
      .materialisePlaces(changed.map(_._1).distinct, tolerance)
      .map(_ =>
        PlaceCheckService.Reclassified(
          reclassified = PointAreas.Count.lifted(changed.count(!_._2)),
          merged = PointAreas.Count.lifted(changed.count(_._2))
        )
      )

  private def merged(from: Place.Id, into: Place.Id)(using WriteTx): Boolean =
    val both = sql"SELECT count(*)::int FROM places WHERE id = $from OR id = $into".query[Int].rows
    if from == into || !both.toOption.flatMap(_.headOption).contains(2) then false
    else
      val _ = sql"""INSERT INTO finding_places (finding_id, place_id)
                    SELECT finding_id, $into FROM finding_places WHERE place_id = $from
                    ON CONFLICT DO NOTHING""".update.written
      val _ = sql"""INSERT INTO place_links (place_id, scheme, external_id, relation, import_source, import_ref,
                                             import_version, item_class, item_geom, item_period)
                    SELECT $into, scheme, external_id, relation, import_source, import_ref, import_version,
                           item_class, item_geom, item_period
                    FROM place_links WHERE place_id = $from
                    ON CONFLICT DO NOTHING""".update.written
      val _ = sql"""INSERT INTO place_relations (child_id, parent_id, kind, period)
                    SELECT child_id, $into, kind, period FROM place_relations
                    WHERE parent_id = $from AND child_id <> $into
                    ON CONFLICT DO NOTHING""".update.written
      val _ = sql"UPDATE events SET place_id = $into WHERE place_id = $from".update.written
      val _ = sql"""UPDATE attestations SET target_id = $into
                    WHERE target_type = 'place' AND target_id = $from""".update.written
      val _ = sql"""UPDATE asset_links SET target_id = $into
                    WHERE target_type = 'place' AND target_id = $from""".update.written
      val _ = sql"UPDATE place_aliases SET place_id = $into WHERE place_id = $from".update.written
      val _ = sql"DELETE FROM places WHERE id = $from".update.written
      val _ = sql"""INSERT INTO place_aliases (alias, place_id) VALUES ($from, $into)
                    ON CONFLICT (alias) DO UPDATE SET place_id = EXCLUDED.place_id""".update.written
      true

  def relocations(using ReadTx): Either[Problems, Vector[GridRelocation]] =
    sql"""SELECT DISTINCT ON (p.id) p.id, p.label, ST_X(p.geom), ST_Y(p.geom),
                 l.scheme || ':' || l.external_id, ST_X(l.item_geom), ST_Y(l.item_geom)
          FROM places p JOIN place_links l ON l.place_id = p.id
          WHERE p.location_precision = 'grid-cell' AND l.item_geom IS NOT NULL
            AND NOT histmersion_grid_centre(ST_X(l.item_geom), ST_Y(l.item_geom))
            AND NOT ST_Equals(l.item_geom, p.geom)
            AND NOT EXISTS (SELECT 1 FROM place_overrides o WHERE o.place_id = p.id AND o.point IS NOT NULL)
          ORDER BY p.id, ST_Distance(p.geom, l.item_geom), l.scheme, l.external_id"""
      .query[RelocationRow]
      .rows
      .map(_.map { case ((id, label, fromLon, fromLat), (ref, lon, lat)) =>
        GridRelocation(
          id = id,
          label = label,
          from = Place.Point(lat = fromLat, lon = fromLon),
          ref = ref,
          to = Place.Point(lat = lat, lon = lon)
        )
      })

  def relocated(moves: Vector[GridRelocation], tolerance: GazetteerService.ToleranceKm)(using
      WriteTx
  ): Either[Problems, PointAreas.Count] =
    val moved = moves.filter { move =>
      sql"""UPDATE places SET geom = ST_SetSRID(ST_MakePoint(${move.to.lon}, ${move.to.lat}), 4326)
            WHERE id = ${move.id} AND GeometryType(geom) = 'POINT'
              AND abs(ST_X(geom) - ${move.from.lon}) < 1e-7
              AND abs(ST_Y(geom) - ${move.from.lat}) < 1e-7""".update.written > 0
    }
    PostgresGazetteerRepository()
      .materialisePlaces(moved.map(_.id), tolerance)
      .map(_ => PointAreas.Count.lifted(moved.size))

  def pointAreaGroups(kinds: Vector[Place.Kind])(using ReadTx): Either[Problems, Vector[PointAreas.Group]] =
    sql"""SELECT p.import_source, p.kind, coalesce(p.start_unknown, false),
                 coalesce(lower_inf(p.period), true), coalesce(upper_inf(p.period), true), count(*)::int
          FROM places p WHERE ${areaSql(sql"p", kinds)}
          GROUP BY 1, 2, 3, 4, 5 ORDER BY 1, 2, 3, 4, 5"""
      .query[GroupRow]
      .rows
      .map(found =>
        found
          .groupMapReduce { case ((source, kind, unknown), (lower, upper, _)) =>
            (source, kind, PointAreas.Dating.of(startUnknown = unknown, lowerOpen = lower, upperOpen = upper))
          }(_._2._3)(_ + _)
          .toVector
          .map { case ((source, kind, dating), places) =>
            PointAreas.Group(source, kind, dating, PointAreas.Count.lifted(places))
          }
      )

  private def listed(row: ListedRow): PointAreas.Listed =
    val ((id, label, source, kind), (unknown, lower, upper), (findings, alone, pinned)) = row
    PointAreas.Listed(
      id,
      label,
      source,
      kind,
      PointAreas.Dating.of(startUnknown = unknown, lowerOpen = lower, upperOpen = upper),
      findings = PointAreas.Count.lifted(findings),
      alone = PointAreas.Count.lifted(alone),
      pinned = PointAreas.Count.lifted(pinned)
    )

  def pointAreaHolders(kinds: Vector[Place.Kind])(using ReadTx): Either[Problems, Vector[PointAreas.Listed]] =
    sql"""WITH a AS MATERIALIZED (
            SELECT p.id, p.label, p.import_source, p.kind, coalesce(p.start_unknown, false) AS su,
                   coalesce(lower_inf(p.period), true) AS li, coalesce(upper_inf(p.period), true) AS ui
            FROM places p WHERE ${areaSql(sql"p", kinds)}),
          held AS (
            SELECT fp.place_id, count(*)::int AS findings,
                   count(*) FILTER (WHERE NOT EXISTS (
                     SELECT 1 FROM finding_places o JOIN places q ON q.id = o.place_id
                     WHERE o.finding_id = fp.finding_id AND o.place_id <> fp.place_id
                       AND NOT (coalesce(q.import_source, '') = ANY($sources::text[]) AND q.kind = ANY($kinds::text[])
                                AND (q.geom IS NULL OR ST_Dimension(q.geom) = 0))))::int AS alone
            FROM finding_places fp JOIN a ON a.id = fp.place_id GROUP BY fp.place_id),
          pinned AS (
            SELECT target_id AS place_id, count(*)::int AS n FROM (
              SELECT target_id FROM attestations WHERE target_type = 'place'
              UNION ALL SELECT target_id FROM asset_links WHERE target_type = 'place'
              UNION ALL SELECT place_id FROM place_overrides) t
            JOIN a ON a.id = t.target_id GROUP BY target_id)
          SELECT a.id, a.label, a.import_source, a.kind, a.su, a.li, a.ui,
                 coalesce(h.findings, 0), coalesce(h.alone, 0), coalesce(n.n, 0)
          FROM a LEFT JOIN held h ON h.place_id = a.id LEFT JOIN pinned n ON n.place_id = a.id
          WHERE h.place_id IS NOT NULL OR n.place_id IS NOT NULL
          ORDER BY a.id COLLATE "C"""".query[ListedRow].rows.map(_.map(listed))

  def pointAreaSample(kinds: Vector[Place.Kind], limit: PointAreas.Count)(using
      ReadTx
  ): Either[Problems, Vector[PointAreas.Listed]] =
    val n = PointAreas.Count.rawOf(limit).max(0)
    sql"""SELECT p.id, p.label, p.import_source, p.kind, coalesce(p.start_unknown, false),
                 coalesce(lower_inf(p.period), true), coalesce(upper_inf(p.period), true), 0, 0, 0
          FROM places p WHERE ${areaSql(sql"p", kinds)}
          ORDER BY p.id COLLATE "C" LIMIT $n""".query[ListedRow].rows.map(_.map(listed))

  def removablePointAreas(kinds: Vector[Place.Kind])(using ReadTx): Either[Problems, Vector[Place.Id]] =
    sql"""SELECT p.id FROM places p WHERE ${areaSql(sql"p", kinds)} AND ${unpinnedSql(sql"p")}
          ORDER BY p.id COLLATE "C"""".query[Place.Id].rows

  def removedPointAreas(ids: Vector[Place.Id], kinds: Vector[Place.Kind], tolerance: GazetteerService.ToleranceKm)(using
      WriteTx
  ): Either[Problems, PointAreas.Removal] =
    for
      locked <- sql"""SELECT p.id FROM places p
                      WHERE p.id = ANY($ids::text[]) AND ${areaSql(sql"p", kinds)} AND ${unpinnedSql(sql"p")}
                      ORDER BY p.id COLLATE "C" FOR UPDATE OF p""".query[Place.Id].rows
      held <- sql"""SELECT DISTINCT f.id, f.citekey FROM finding_places fp JOIN findings f ON f.id = fp.finding_id
                    WHERE fp.place_id = ANY($locked::text[]) ORDER BY f.id, f.citekey"""
        .query[(FindingPlaces.Finding.Id, FindingCheck.Citekey)]
        .rows
      named <- sql"""SELECT DISTINCT f.citekey FROM findings f
                     WHERE btrim(coalesce(f.region_name, '')) <> ''
                       AND histmersion_place_key(btrim(f.region_name)) IN (
                         SELECT histmersion_place_key(label) FROM places WHERE id = ANY($locked::text[])
                         UNION SELECT histmersion_place_key(name) FROM place_names WHERE place_id = ANY($locked::text[]))
                       AND EXISTS (
                         SELECT 1 FROM places s
                         WHERE histmersion_place_key(s.label) = histmersion_place_key(btrim(f.region_name))
                           AND NOT ${PostgresGazetteerRepository.importedSql(sql"s")}
                           AND ${PostgresGazetteerRepository.explicitOnlySql(sql"s")})
                     ORDER BY f.citekey""".query[FindingCheck.Citekey].rows
      removed = deleted(locked)
      citekeys = (held.map(_._2) ++ named).distinct.sortBy(FindingCheck.Citekey.rawOf)
      uids <- sql"SELECT uid FROM sources WHERE citekey = ANY($citekeys::text[]) ORDER BY uid".query[Id[Record]].rows
      _ <- PostgresGazetteerRepository().materialiseSources(uids, tolerance)
    yield PointAreas.Removal(
      removed = PointAreas.Count.lifted(removed),
      remaining = PointAreas.Count.none,
      findings = PointAreas.Count.lifted(held.size),
      sources = PointAreas.Count.lifted(citekeys.size)
    )

  private def deleted(ids: Vector[Place.Id])(using WriteTx): Int =
    if ids.isEmpty then 0
    else
      val _ = sql"DELETE FROM finding_places WHERE place_id = ANY($ids::text[])".update.written
      val _ = sql"DELETE FROM place_names WHERE place_id = ANY($ids::text[])".update.written
      val _ = sql"DELETE FROM place_links WHERE place_id = ANY($ids::text[])".update.written
      val _ = sql"DELETE FROM place_descriptions WHERE place_id = ANY($ids::text[])".update.written
      val _ = sql"DELETE FROM place_types WHERE place_id = ANY($ids::text[])".update.written
      val _ = sql"DELETE FROM place_footprints WHERE place_id = ANY($ids::text[])".update.written
      val _ =
        sql"DELETE FROM place_relations WHERE child_id = ANY($ids::text[]) OR parent_id = ANY($ids::text[])".update.written
      val _ = sql"DELETE FROM place_aliases WHERE place_id = ANY($ids::text[])".update.written
      val _ = sql"DELETE FROM place_overrides WHERE place_id = ANY($ids::text[])".update.written
      sql"DELETE FROM places WHERE id = ANY($ids::text[])".update.written
