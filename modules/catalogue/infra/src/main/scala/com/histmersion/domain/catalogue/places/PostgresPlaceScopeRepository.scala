package com.histmersion.domain.catalogue.places

import com.augustnagro.magnum.{sql, Frag}
import com.histmersion.domain.catalogue.places.stored.NodeRow
import com.histmersion.domain.kernel.database.ReadTx
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.domain.kernel.time.Period
import com.histmersion.kernel.boundary.db.NewtypeDb.given
import com.histmersion.kernel.boundary.db.PeriodDb.given
import com.histmersion.kernel.boundary.db.TextArrayDb.given
import com.histmersion.util.database.Sql.rows

object PostgresPlaceScopeRepository:
  def upward(ids: Vector[Place.Id]): Frag =
    sql"""WITH RECURSIVE up(id) AS (
            SELECT p.id FROM places p WHERE p.id = ANY($ids::text[])
            UNION
            SELECT r.parent_id FROM place_relations r JOIN up ON r.child_id = up.id WHERE r.kind = 'part_of')"""

final class PostgresPlaceScopeRepository extends Place.Scope.Repository:
  def scopeOf(asked: Vector[Place.Id], period: Option[Period])(using ReadTx): Either[Problems, Place.Scope] =
    targets(asked).flatMap { found =>
      val reaches = found.map((wanted, place, label) =>
        within(place, period).map(ids => wanted -> Place.Scope.Reach(place = place, label = label, within = ids))
      )
      reaches
        .collectFirst { case Left(problems) => problems }
        .toLeft(Place.Scope(reaches.collect { case Right(reach) => reach }.toMap))
    }

  def named(parts: Vector[Place.Name])(using ReadTx): Either[Problems, Map[Place.Name, Vector[Place.Id]]] =
    sql"""SELECT a.part, coalesce(array_agg(DISTINCT n.place_id ORDER BY n.place_id) FILTER (WHERE n.place_id IS NOT NULL), '{}')
          FROM unnest($parts::text[]) AS a(part)
          LEFT JOIN place_names n
            ON n.name ILIKE '%' || replace(replace(replace(a.part, '#', '##'), '%', '#%'), '_', '#_') || '%' ESCAPE '#'
          GROUP BY a.part"""
      .query[(Place.Name, Vector[Place.Id])]
      .rows
      .map(_.toMap)

  def labelled(ids: Vector[Place.Id])(using ReadTx): Either[Problems, Vector[Place]] =
    sql"""SELECT id, label, coalesce(import_source IN ('wikidata', 'geonames', 'tgn'), false)
          FROM places WHERE id = ANY($ids::text[]) ORDER BY label, id"""
      .query[(Place.Id, Place.Label, Boolean)]
      .rows
      .map(
        _.map((id, label, imported) =>
          Place(
            id = id,
            label = label,
            provenance = if imported then Place.Provenance.Imported else Place.Provenance.Curated
          )
        )
      )

  def called(names: Vector[Place.Name])(using ReadTx): Either[Problems, Map[Place.Name, Place.Called]] =
    sql"""SELECT a.name, p.id, coalesce((p.properties->>'contested')::boolean, false)
          FROM unnest($names::text[]) AS a(name)
          CROSS JOIN LATERAL (
            SELECT x.id, x.properties FROM place_names pn JOIN places x ON x.id = pn.place_id
             WHERE lower(pn.name) = lower(a.name)
             ORDER BY (lower(x.label) = lower(a.name)) DESC, x.id LIMIT 1) p
          ORDER BY a.name"""
      .query[(Place.Name, Place.Id, Boolean)]
      .rows
      .map(
        _.map((name, id, contested) =>
          name -> Place.Called(
            id = id,
            standing = if contested then Place.Standing.Contested else Place.Standing.Settled
          )
        ).toMap
      )

  def gazetteer(ids: Vector[Place.Id])(using ReadTx): Either[Problems, Place.Gazetteer] =
    for
      nodes <- sql"""${PostgresPlaceScopeRepository.upward(ids)}
                     SELECT p.id, p.label, p.kind, lower(p.period), upper(p.period) - 1,
                            coalesce((p.properties->>'contested')::boolean, false),
                            coalesce((p.properties->>'withdrawn')::boolean, false)
                       FROM places p JOIN up ON up.id = p.id ORDER BY p.id"""
        .query[NodeRow]
        .rows
      relations <- sql"""${PostgresPlaceScopeRepository.upward(ids)}
                         SELECT r.child_id, r.parent_id, lower(r.period), upper(r.period) - 1
                           FROM place_relations r
                          WHERE r.kind = 'part_of'
                            AND r.child_id IN (SELECT id FROM up) AND r.parent_id IN (SELECT id FROM up)
                          ORDER BY r.child_id, r.parent_id"""
        .query[(Place.Id, Place.Id, Option[Place.Moment], Option[Place.Moment])]
        .rows
    yield Place.Gazetteer(
      nodes = nodes.map(_.node),
      links = relations.map((child, parent, start, end) =>
        Place.Link(child = child, parent = parent, bounds = Place.Bounds(start = start, end = end))
      )
    )

  private def targets(
      asked: Vector[Place.Id]
  )(using ReadTx): Either[Problems, Vector[(Place.Id, Place.Id, Place.Label)]] =
    sql"""SELECT a.asked, p.id, p.label
          FROM unnest($asked::text[]) AS a(asked)
          JOIN places p ON p.id = coalesce(
            (SELECT x.id FROM places x WHERE x.id = a.asked),
            (SELECT r.place_id FROM place_aliases r WHERE r.alias = a.asked))
          ORDER BY a.asked"""
      .query[(Place.Id, Place.Id, Place.Label)]
      .rows

  private def within(place: Place.Id, period: Option[Period])(using ReadTx): Either[Problems, Vector[Place.Id]] =
    sql"""WITH RECURSIVE d(id) AS (
            SELECT $place::text
            UNION
            SELECT r.child_id FROM place_relations r
            JOIN d ON r.parent_id = d.id
            JOIN places c ON c.id = r.child_id
            WHERE coalesce(c.import_source, '') NOT IN ('wikidata', 'geonames', 'tgn')
              AND ($period::int8range IS NULL OR r.period && $period::int8range)
          )
          SELECT d.id FROM d JOIN places p ON p.id = d.id ORDER BY d.id COLLATE "C""""
      .query[Place.Id]
      .rows
