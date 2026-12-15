package com.histmersion
package domain.catalogue.places

import domain.kernel.database.ReadTx
import domain.kernel.problem.Problems
import kernel.boundary.db.NewtypeDb.given
import util.database.Sql.rows

import com.augustnagro.magnum.sql

final class PostgresPictureEquivalents extends PictureEquivalentsService.Repository:
  def equivalents(place: Place.Id, distance: PictureEquivalentsService.Degrees)(using
      ReadTx
  ): Either[Problems, PictureEquivalentsService.Equivalents] =
    sql"""WITH p AS (SELECT id, label, geom FROM places WHERE id = $place),
      eq AS (
        SELECT id FROM p
        UNION SELECT alias FROM place_aliases WHERE place_id = $place
        UNION SELECT q.id FROM p JOIN places q ON histmersion_place_key(q.label) = histmersion_place_key(p.label)
          AND q.id <> p.id AND $distance > 0 AND ST_Dimension(p.geom) = 0 AND ST_Dimension(q.geom) = 0
          AND ST_DWithin(q.geom, p.geom, $distance)),
      qids AS (
        SELECT pl.external_id AS qid FROM place_links pl JOIN eq ON pl.place_id = eq.id
          WHERE pl.scheme = 'wikidata' AND pl.relation = 'exact_match'
        UNION SELECT 'Q' || substr(id, 11) FROM eq WHERE id ~ '^wikidata_q[1-9][0-9]*$$')
      SELECT id, item FROM (SELECT id, NULL::text AS item FROM eq
        UNION ALL SELECT NULL::text, qid FROM qids) AS selected
      ORDER BY id COLLATE "C" NULLS LAST, item COLLATE "C" NULLS LAST"""
      .query[(Option[Place.Id], Option[PictureEquivalentsService.Item])]
      .rows
      .map(found => PictureEquivalentsService.Equivalents(found.flatMap(_._1), found.flatMap(_._2)))
