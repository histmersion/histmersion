package com.histmersion
package domain.catalogue.places

import kernel.boundary.db.NewtypeDb.given
import util.database.{Instance, TestDatabase}
import util.database.Sql.written

import com.augustnagro.magnum.sql

final class PostgresPictureEquivalentsSuite extends PictureEquivalentsContract:
  protected def fixture[A](use: PictureEquivalentsService => A): A =
    TestDatabase.scratch("picture_equivalents", collation = TestDatabase.Collation.Linguistic) { settings =>
      TestDatabase.opened(settings, Instance.Holder("picture-equivalents-suite")) { database =>
        val _ = database.migrate().getOrElse(fail("no schema"))
        val seeded = database.transactor.write {
          PictureEquivalentsContract.sites.reverse.foreach { site =>
            val _ = sql"""INSERT INTO places (id, label, kind, geom, creator) VALUES
              (${site.id}, ${site.label}, 'site', ST_GeomFromGeoJSON(${site.geometry}),
              '{"kind":"unattributed","surface":"rest"}')""".update.written
          }
          val _ = sql"""INSERT INTO place_aliases (alias, place_id) VALUES ('wikidata_q9', 'zz_site')""".update.written
          val _ = sql"""INSERT INTO place_links (place_id, scheme, external_id, relation) VALUES
            ('zz_A', 'wikidata', 'Q2', 'exact_match'), ('zz_é', 'wikidata', 'Q10', 'exact_match'),
            ('zz_site', 'wikidata', 'Q999', 'related')""".update.written
          Right(())
        }
        assertEquals(seeded, Right(()))
        use(PictureEquivalentsService(database.transactor, PostgresPictureEquivalents()))
      }
    }
