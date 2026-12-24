package com.histmersion
package domain.catalogue.places

import util.database.{Instance, SourcePlacesLaw, TestDatabase}
import util.database.Sql.written

import com.augustnagro.magnum.sql

import java.time.{Clock, Instant, ZoneOffset}

final class PostgresPlaceCheckServiceSuite extends PlaceCheckServiceContract:
  protected def withService[A](places: Vector[PlaceCheckServiceContract.Seed])(use: PlaceCheckService => A): A =
    TestDatabase.scratch("catalogue_place_checks") { connection =>
      TestDatabase.opened(connection, Instance.Holder("place-check-suite")) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        val seeded = database.transactor.write(
          Right(places.foreach { seed =>
            val _ = sql"""INSERT INTO places (id, label, kind, geom, properties, import_source, dataset, creator)
                          VALUES (${seed.id}, ${seed.label}, ${seed.kind},
                                  ST_SetSRID(ST_MakePoint(10.3, 10.3), 4326), ${seed.properties}::jsonb,
                                  ${seed.source}, 'seed', '{"kind": "unattributed", "surface": "rest"}'::jsonb)""".update.written
          })
        )
        val _ = seeded.getOrElse(fail("seeding failed"))
        SourcePlacesLaw.held(database)(
          use(
            PlaceCheckService(
              database.transactor,
              PostgresPlaceCheckRepository(),
              settings,
              Clock.fixed(Instant.parse("2026-12-17T00:00:00Z"), ZoneOffset.UTC)
            )
          )
        )
      }
    }
