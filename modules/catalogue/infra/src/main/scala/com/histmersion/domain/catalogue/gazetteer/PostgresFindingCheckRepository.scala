package com.histmersion
package domain.catalogue.gazetteer

import domain.catalogue.places.{FindingPlaces, Place}
import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import kernel.boundary.db.NewtypeDb.given
import kernel.boundary.db.TextArrayDb.given
import util.data.exchange.Bundle
import util.database.Sql.{rows, written}
import util.identity.Record

import com.augustnagro.magnum.sql

final class PostgresFindingCheckRepository extends FindingCheckService.Repository:
  private type LocatedRow = (
      (FindingPlaces.Finding.Id, FindingCheck.Citekey, FindingCheck.Name, Option[FindingCheck.Name]),
      (Place.Lon, Place.Lat, Option[Long], Option[Long])
  )

  private type NamedRow =
    ((FindingPlaces.Finding.Id, FindingCheck.Citekey, FindingCheck.Name), (Option[Long], Option[Long]))

  private type PlaceholderRow = (
      (FindingPlaces.Finding.Id, FindingCheck.Citekey, Option[FindingCheck.Name], Place.Lon),
      (Place.Lat, Option[Long], Option[Long])
  )

  private def periodOf(from: Option[Long], to: Option[Long]): Option[Place.Period] =
    Geocode.periodOf(from = from.flatMap(Gazetteer.YearLong.year), to = to.flatMap(Gazetteer.YearLong.year))

  def legacyPoints(using ReadTx): Either[Problems, Vector[FindingCheck.Located]] =
    sql"""WITH asked AS (
            SELECT DISTINCT ON (f.id) f.id, btrim(p->>'place') AS place
            FROM findings f
            JOIN jobs j ON j.kind = 'agent' AND j.pipeline = 'enrich-source' AND j.target_id = f.citekey
            JOIN agent_steps s ON s.job_id = j.id AND s.status = 'done' AND s.name LIKE 'findings-%'
            CROSS JOIN LATERAL jsonb_array_elements(s.output->'findings') p
            WHERE f.geom IS NOT NULL AND p->>'claim' = f.claim AND btrim(coalesce(p->>'place', '')) <> ''
            ORDER BY f.id, j.created_at DESC, j.id DESC, s.seq DESC, s.attempt DESC, p->>'place'
          ), named AS (
            SELECT f.id, f.citekey, coalesce(a.place, btrim(f.region_name)) AS name, f.region_name,
                   ST_X(f.geom) AS lon, ST_Y(f.geom) AS lat, lower(f.period) AS p0, upper(f.period) - 1 AS p1
            FROM findings f LEFT JOIN asked a ON a.id = f.id
            WHERE f.geom IS NOT NULL AND coalesce(a.place, btrim(f.region_name), '') <> ''
          ), names AS (
            SELECT DISTINCT name FROM named
          ), hits AS (
            SELECT n.name, p.id FROM names n JOIN places p ON lower(p.label) = lower(n.name)
            UNION
            SELECT n.name, m.place_id FROM names n JOIN place_names m ON lower(m.name) = lower(n.name)
          ), legacy AS (
            SELECT DISTINCT ON (h.name) h.name, ST_PointOnSurface(p.geom) AS pt
            FROM hits h JOIN places p ON p.id = h.id
            WHERE p.geom IS NOT NULL
            ORDER BY h.name, CASE p.kind WHEN 'site' THEN 0 WHEN 'feature' THEN 1 WHEN 'polity' THEN 2 ELSE 3 END,
                     ST_Area(p.geom), p.id
          )
          SELECT n.id, n.citekey, n.name, n.region_name, n.lon, n.lat, n.p0, n.p1
          FROM named n JOIN legacy l ON l.name = n.name
          WHERE abs(ST_X(l.pt) - n.lon) < 1e-7 AND abs(ST_Y(l.pt) - n.lat) < 1e-7
          ORDER BY n.citekey COLLATE "C", n.id COLLATE "C""""
      .query[LocatedRow]
      .rows
      .map(_.map { case ((id, citekey, name, stored), (lon, lat, from, to)) =>
        FindingCheck.Located(
          id,
          citekey,
          name,
          stored,
          Place.Point(lat = lat, lon = lon),
          periodOf(from = from, to = to)
        )
      })

  def unplaced(using ReadTx): Either[Problems, Vector[FindingCheck.Named]] =
    sql"""SELECT f.id, f.citekey, btrim(f.region_name), lower(f.period), upper(f.period) - 1
          FROM findings f
          WHERE f.geom IS NULL AND btrim(coalesce(f.region_name, '')) <> ''
          ORDER BY f.citekey COLLATE "C", f.id COLLATE "C""""
      .query[NamedRow]
      .rows
      .map(_.map { case ((id, citekey, name), (from, to)) =>
        FindingCheck.Named(id, citekey, name, periodOf(from = from, to = to))
      })

  def placeholders(using ReadTx): Either[Problems, Vector[FindingCheck.Placeholder]] =
    sql"""SELECT f.id, f.citekey, nullif(btrim(f.region_name), ''), ST_X(f.geom), ST_Y(f.geom),
                 lower(f.period), upper(f.period) - 1
          FROM findings f
          WHERE f.geom IS NOT NULL AND ${PostgresGazetteerRepository.placeholderSql(sql"f")}
          ORDER BY f.citekey COLLATE "C", f.id COLLATE "C""""
      .query[PlaceholderRow]
      .rows
      .map(_.map { case ((id, citekey, name, lon), (lat, from, to)) =>
        FindingCheck.Placeholder(id, citekey, name, Place.Point(lat = lat, lon = lon), periodOf(from = from, to = to))
      })

  def moved(moves: Vector[FindingCheck.Move], at: Bundle.Time, tolerance: GazetteerService.ToleranceKm)(using
      WriteTx
  ): Either[Problems, FindingCheck.Count] =
    val done = moves.filter { move =>
      val from = move.located.point
      sql"""UPDATE findings SET geom = ST_SetSRID(ST_MakePoint(${move.to.lon}, ${move.to.lat}), 4326),
                                region_name = ${move.asked}
            WHERE id = ${move.located.finding}
              AND abs(ST_X(geom) - ${from.lon}) < 1e-7 AND abs(ST_Y(geom) - ${from.lat}) < 1e-7""".update.written > 0
    }
    touched(done.map(_.located.citekey), at, tolerance).map(_ => FindingCheck.Count.lifted(done.size))

  def placed(placements: Vector[FindingCheck.Placement], at: Bundle.Time, tolerance: GazetteerService.ToleranceKm)(using
      WriteTx
  ): Either[Problems, FindingCheck.Count] =
    val done = placements.filter { placement =>
      sql"""UPDATE findings SET geom = ST_SetSRID(ST_MakePoint(${placement.to.lon}, ${placement.to.lat}), 4326)
            WHERE id = ${placement.named.finding} AND geom IS NULL
              AND btrim(coalesce(region_name, '')) = ${placement.named.name}""".update.written > 0
    }
    touched(done.map(_.named.citekey), at, tolerance).map(_ => FindingCheck.Count.lifted(done.size))

  private def touched(citekeys: Vector[FindingCheck.Citekey], at: Bundle.Time, tolerance: GazetteerService.ToleranceKm)(
      using WriteTx
  ): Either[Problems, Unit] =
    if citekeys.isEmpty then Right(())
    else
      val distinct = citekeys.distinct
      val _ = sql"""UPDATE sources SET updated_at = $at
                    WHERE citekey = ANY($distinct::text[]) AND updated_at IS DISTINCT FROM $at""".update.written
      sql"SELECT uid FROM sources WHERE citekey = ANY($distinct::text[]) ORDER BY uid"
        .query[Id[Record]]
        .rows
        .flatMap(PostgresGazetteerRepository().materialiseSources(_, tolerance))
