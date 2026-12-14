package com.histmersion
package domain.catalogue.places

import domain.kernel.time.Year
import kernel.boundary.db.NewtypeDb.given
import util.database.{Instance, TestDatabase}
import util.database.Sql.written

import com.augustnagro.magnum.sql

final class PostgresPictureCatalogueSuite extends PictureCatalogueContract:
  protected def fixture[A](use: PictureCatalogueService => A): A =
    TestDatabase.scratch("picture_catalogue", collation = TestDatabase.Collation.Linguistic) { settings =>
      TestDatabase.opened(settings, Instance.Holder("picture-catalogue-suite")) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        val seeded = database.transactor.write {
          val _ = sql"""INSERT INTO sources (citekey, title, creator)
            VALUES ('zz_src', 'Source', '{"kind":"unattributed","surface":"rest"}')""".update.written
          PictureCatalogueContract.sites.reverse.foreach { site =>
            val start = if site.id == Place.Id("zz_unknown") then Some(Year(-1000L)) else site.period.start
            val unknown = if site.id == Place.Id("zz_unknown") then Place.StartUnknown(literal = true)
            else Place.StartUnknown(literal = false)
            val _ = sql"""INSERT INTO places (id, label, kind, period, start_unknown, geom, creator)
              VALUES (${site.id}, ${site.label}, ${site.kind},
                int8range($start, ${site.period.end}, '[]'), $unknown,
                ST_SetSRID(ST_MakePoint(${site.point.map(_.lon)}, ${site.point.map(_.lat)}), 4326),
                '{"kind":"unattributed","surface":"rest"}')""".update.written
          }
          PictureCatalogueContract.names.reverse.foreach { name =>
            val _ =
              sql"""INSERT INTO place_names (place_id, name) VALUES (${name.place}, ${name.name})""".update.written
          }
          PictureCatalogueContract.links.reverse.foreach { link =>
            val _ = sql"""INSERT INTO place_links (place_id, scheme, external_id, relation)
              VALUES (${link.place}, ${link.scheme}, ${link.externalId}, ${link.relation})""".update.written
          }
          PictureCatalogueContract.placements.reverse.foreach { placement =>
            val _ = sql"""INSERT INTO findings (id, citekey, claim, creator)
              VALUES (${placement.finding}, 'zz_src', 'Finding', '{"kind":"unattributed","surface":"rest"}')""".update.written
            val _ = sql"""INSERT INTO finding_places (place_id, finding_id)
              VALUES (${placement.place}, ${placement.finding})""".update.written
          }
          val _ =
            sql"""INSERT INTO events (id, label, kind, not_before, not_after, historicity, scale, wikidata, creator)
            VALUES ('zz_event', 'Event', 'battle', -100, -90, 'attested', 'local', 'Q123',
              '{"kind":"unattributed","surface":"rest"}')""".update.written
          Right(())
        }
        assertEquals(seeded, Right(()))
        use(PictureCatalogueService(database.transactor, PostgresPictureCatalogue()))
      }
    }
