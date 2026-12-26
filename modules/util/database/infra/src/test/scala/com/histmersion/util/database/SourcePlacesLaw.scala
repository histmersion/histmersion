package com.histmersion
package util.database

import util.database.Sql.rows

import com.augustnagro.magnum.sql

object SourcePlacesLaw:
  def differences(database: Database): Vector[String] =
    database.transactor
      .read(
        sql"""WITH specified AS MATERIALIZED (
                SELECT d.citekey, d.place_id, p.label
                  FROM (SELECT DISTINCT f.citekey, fp.place_id
                          FROM findings f JOIN finding_places fp ON fp.finding_id = f.id) d
                  JOIN places p ON p.id = d.place_id),
              counted AS (SELECT citekey, label, count(*)::int AS places FROM specified GROUP BY citekey, label)
              SELECT found FROM (
                SELECT 'missing ' || citekey || ' at ' || place_id || ' as ' || label AS found
                  FROM (SELECT * FROM specified EXCEPT SELECT citekey, place_id, label FROM source_places) d
                UNION ALL
                SELECT 'stale ' || citekey || ' at ' || place_id || ' as ' || label
                  FROM (SELECT citekey, place_id, label FROM source_places EXCEPT SELECT * FROM specified) d
                UNION ALL
                SELECT 'uncounted ' || citekey || ' label ' || label || ' x' || places
                  FROM (SELECT * FROM counted EXCEPT SELECT citekey, label, places FROM source_place_labels) d
                UNION ALL
                SELECT 'miscounted ' || citekey || ' label ' || label || ' x' || places
                  FROM (SELECT citekey, label, places FROM source_place_labels EXCEPT SELECT * FROM counted) d) all_found
              ORDER BY found COLLATE "C""""
          .query[String]
          .rows
      )
      .fold(problems => Vector(s"the specification could not be read: ${problems.toString}"), identity)

  def held[A](database: Database)(result: A): A =
    val found = differences(database)
    if found.nonEmpty then
      throw AssertionError(
        s"source_places or source_place_labels differ from their specification:\n${found.mkString("\n")}"
      )
    result
