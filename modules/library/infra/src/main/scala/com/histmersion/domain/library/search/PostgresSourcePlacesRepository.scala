package com.histmersion
package domain.library.search

import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.problem.Problems
import domain.library.Citekey
import kernel.boundary.db.NewtypeDb.given
import util.database.Sql.{rows, written}

import com.augustnagro.magnum.{sql, Frag}

final class PostgresSourcePlacesRepository extends SourcePlaces.Repository:
  def drift(using ReadTx): Either[Problems, Vector[SourcePlaces.Drift]] =
    sql"""WITH specified AS MATERIALIZED (${PostgresSourcePlacesRepository.specified}),
               missing AS (SELECT d.citekey, count(*)::int AS n
                             FROM (SELECT citekey, place_id, label FROM specified
                                   EXCEPT SELECT citekey, place_id, label FROM source_places) d GROUP BY d.citekey),
               stale AS (SELECT d.citekey, count(*)::int AS n
                           FROM (SELECT citekey, place_id, label FROM source_places
                                 EXCEPT SELECT citekey, place_id, label FROM specified) d GROUP BY d.citekey),
               counted AS (SELECT citekey, label, count(*)::int AS places FROM source_places GROUP BY citekey, label),
               labels AS (SELECT d.citekey, count(*)::int AS n
                            FROM ((SELECT citekey, label, places FROM counted
                                   EXCEPT SELECT citekey, label, places FROM source_place_labels)
                                  UNION ALL
                                  (SELECT citekey, label, places FROM source_place_labels
                                   EXCEPT SELECT citekey, label, places FROM counted)) d GROUP BY d.citekey)
          SELECT k.citekey, coalesce(m.n, 0), coalesce(s.n, 0), coalesce(l.n, 0)
            FROM (SELECT citekey FROM missing UNION SELECT citekey FROM stale UNION SELECT citekey FROM labels) k
            LEFT JOIN missing m ON m.citekey = k.citekey
            LEFT JOIN stale s ON s.citekey = k.citekey
            LEFT JOIN labels l ON l.citekey = k.citekey
           ORDER BY k.citekey COLLATE "C""""
      .query[(Citekey, SourcePlaces.Count, SourcePlaces.Count, SourcePlaces.Count)]
      .rows
      .map(
        _.map((citekey, missing, stale, labels) =>
          SourcePlaces.Drift(citekey = citekey, missing = missing, stale = stale, labels = labels)
        )
      )

  def rebuild(using WriteTx): Either[Problems, SourcePlaces.Rebuilt] =
    val _ = sql"LOCK TABLE findings, finding_places, places IN SHARE MODE".update.written
    val _ = sql"TRUNCATE source_places".update.written
    val links =
      sql"INSERT INTO source_places (citekey, place_id, label) ${PostgresSourcePlacesRepository.specified}".update.written
    Right(SourcePlaces.Rebuilt(SourcePlaces.Count.written(links)))

object PostgresSourcePlacesRepository:
  def specified: Frag =
    sql"""SELECT d.citekey, d.place_id, p.label
            FROM (SELECT DISTINCT f.citekey, fp.place_id
                    FROM findings f JOIN finding_places fp ON fp.finding_id = f.id) d
            JOIN places p ON p.id = d.place_id"""
