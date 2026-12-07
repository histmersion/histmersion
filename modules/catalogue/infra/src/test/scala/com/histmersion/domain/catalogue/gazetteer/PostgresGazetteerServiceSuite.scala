package com.histmersion.domain.catalogue.gazetteer

import com.augustnagro.magnum.sql
import com.histmersion.util.database.Sql.written
import com.histmersion.util.database.{Database, Instance, TestDatabase}

final class PostgresGazetteerServiceSuite extends GazetteerServiceContract:
  private def application: Instance.Holder = Instance.Holder("gazetteer-service-suite")

  private def seed(database: Database): Unit =
    val seeded = database.transactor.write(
      Right {
        val _ =
          sql"""INSERT INTO sources (citekey, title, creator) VALUES ('zzsrc', 'Zz source', '{"kind": "unattributed", "surface": "rest"}')""".update.written
        val _ =
          sql"""INSERT INTO findings (id, citekey, claim, geom, period, creator)
                VALUES ('zzf1', 'zzsrc', 'a claim', ST_SetSRID(ST_GeomFromGeoJSON($pointGeom), 4326), '[-1300,-1289)'::int8range, '{"kind": "unattributed", "surface": "rest"}')""".update.written
        0
      }
    )
    val _ = seeded.getOrElse(fail("seeding failed"))

  protected def withService[A](use: (GazetteerService, Gazetteer.Files) => A): A =
    TestDatabase.scratch("catalogue_gazetteer") { settings =>
      TestDatabase.opened(settings, application) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        seed(database)
        use(
          GazetteerService(
            transactor = database.transactor,
            repository = PostgresGazetteerRepository(),
            site = site
          ),
          gazetteerFiles()
        )
      }
    }
