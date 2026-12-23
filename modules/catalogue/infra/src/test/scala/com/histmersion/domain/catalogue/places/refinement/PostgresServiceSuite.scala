package com.histmersion
package domain.catalogue.places.refinement

import domain.catalogue.gazetteer.GazetteerService
import domain.catalogue.places.{Place, PlaceService, PostgresPlaceRepository}
import domain.kernel.time.Year
import util.database.{Instance, TestDatabase}
import util.database.Sql.written

import com.augustnagro.magnum.sql

final class PostgresServiceSuite extends ServiceContract:
  protected def withService[A](use: (Service, PlaceService) => A): A =
    TestDatabase.scratch("catalogue_refinement") { settings =>
      TestDatabase.opened(settings, Instance.Holder("refinement-contract")) { database =>
        val _ = database.migrate().getOrElse(fail("migration failed"))
        val seeded = database.transactor.write(Right {
          val _ = sql"""INSERT INTO sources (citekey, title, creator)
              VALUES ('zz_refine', 'Crafted refinement fixture', '{"kind":"unattributed","surface":"rest"}')""".update.written
          val _ = sql"""INSERT INTO places (id, label, kind, import_source, properties, creator)
              SELECT id, label, 'site', source, properties::jsonb, '{"kind":"unattributed","surface":"rest"}'::jsonb
              FROM (VALUES
                ('wikidata_q1', 'Mapped', 'wikidata', '{"class":"Q515"}'),
                ('wikidata_q2', 'Unmapped', 'wikidata', '{}'),
                ('wikidata_q3', 'Foreign', 'geonames', '{}'),
                ('wikidata_q0', 'Invalid', 'wikidata', '{}'),
                ('wikidata_q5', 'Empty claims', 'wikidata', '{}')
              ) AS fixture(id, label, source, properties)""".update.written
          val _ = sql"""INSERT INTO findings (id, citekey, claim, creator)
              SELECT id, 'zz_refine', 'Crafted map placement', '{"kind":"unattributed","surface":"rest"}'::jsonb
              FROM unnest(ARRAY['zz_refine1','zz_refine3','zz_refine0']) AS id""".update.written
          val _ = sql"""INSERT INTO finding_places (finding_id, place_id) VALUES
              ('zz_refine1','wikidata_q1'), ('zz_refine3','wikidata_q3'),
              ('zz_refine0','wikidata_q0')""".update.written
          val _ = sql"""INSERT INTO assets (uid, citekey, name, mime, bytes, sha256, creator)
              VALUES ('00000000-0000-7000-8000-000000000001', 'zz_refine', 'Crafted image', 'image/png',
                decode('', 'hex'), 'crafted', '{"kind":"unattributed","surface":"rest"}')""".update.written
          val _ = sql"""INSERT INTO media_links (asset_uid, target_type, target_id, role)
              VALUES ('00000000-0000-7000-8000-000000000001', 'place', 'wikidata_q5', 'image')""".update.written
          ()
        })
        val _ = seeded.getOrElse(fail("seeding failed"))
        use(
          Service(database.transactor, PostgresRepository()),
          PlaceService(
            database.transactor,
            PostgresPlaceRepository(GazetteerService.ToleranceKm(10.0)),
            PlaceService.Site(Year(1800L), Place.Search.Candidates(200))
          )
        )
      }
    }
