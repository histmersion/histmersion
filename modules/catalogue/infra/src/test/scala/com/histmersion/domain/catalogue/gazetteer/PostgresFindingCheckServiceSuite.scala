package com.histmersion
package domain.catalogue.gazetteer

import util.database.{Instance, SourcePlacesLaw, TestDatabase}
import util.database.Sql.written

import com.augustnagro.magnum.sql

import java.time.{Clock, Instant, ZoneOffset}

final class PostgresFindingCheckServiceSuite extends FindingCheckServiceContract:
  private def creator: String = """{"kind": "unattributed", "surface": "rest"}"""

  protected def withServices[A](findings: Vector[FindingCheckServiceContract.Seed])(
      use: (GazetteerService, FindingCheckService) => A
  ): A =
    TestDatabase.scratch("catalogue_finding_checks") { connection =>
      TestDatabase.opened(connection, Instance.Holder("finding-check-suite")) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        val seeded = database.transactor.write(
          Right {
            val _ = sql"""INSERT INTO sources (citekey, title, creator)
                          VALUES ('zxs2019_places', 'Places', $creator::jsonb)""".update.written
            findings.foreach { seed =>
              val lon = seed.at.map(_._1)
              val lat = seed.at.map(_._2)
              val _ = sql"""INSERT INTO findings (id, citekey, claim, region_name, geom, period, creator)
                            VALUES (${seed.id}, 'zxs2019_places', ${seed.id}, ${seed.name},
                                    CASE WHEN $lon::float8 IS NULL THEN NULL
                                         ELSE ST_SetSRID(ST_MakePoint($lon::float8, $lat::float8), 4326) END,
                                    '[-1500,-1399)'::int8range, $creator::jsonb)""".update.written
            }
          }
        )
        val _ = seeded.getOrElse(fail("seeding failed"))
        SourcePlacesLaw.held(database)(
          use(
            GazetteerService(database.transactor, PostgresGazetteerRepository(), site),
            FindingCheckService(
              database.transactor,
              PostgresFindingCheckRepository(),
              PostgresGazetteerRepository(),
              settings,
              Clock.fixed(Instant.parse("2026-12-17T00:00:00Z"), ZoneOffset.UTC)
            )
          )
        )
      }
    }
