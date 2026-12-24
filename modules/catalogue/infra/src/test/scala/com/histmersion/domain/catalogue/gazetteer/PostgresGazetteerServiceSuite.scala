package com.histmersion.domain.catalogue.gazetteer

import com.augustnagro.magnum.sql
import com.histmersion.domain.kernel.creator.Creator
import com.histmersion.domain.kernel.grant.Granted
import com.histmersion.domain.kernel.principal.Principal
import com.histmersion.util.database.Sql.{rows, written}
import com.histmersion.util.database.{Database, Instance, SourcePlacesLaw, TestDatabase}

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
        SourcePlacesLaw.held(database)(
          use(
            GazetteerService(
              transactor = database.transactor,
              repository = PostgresGazetteerRepository(),
              site = site
            ),
            gazetteerFiles()
          )
        )
      }
    }

  test(
    "on Postgres the land rows land, the places_clip_to_land trigger clips the polity and the extent footprint syncs"
  ):
    TestDatabase.scratch("catalogue_gazetteer_land") { settings =>
      TestDatabase.opened(settings, application) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        seed(database)
        given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
        given Creator = creator
        val service = GazetteerService(
          transactor = database.transactor,
          repository = PostgresGazetteerRepository(),
          site = site
        )
        val _ = service.replaceLand(
          Vector(Gazetteer.GazGeometry.GeoJson.Text.lifted(polygonGeom))
        )
        val landCount = database.transactor
          .read(sql"SELECT count(*)::int FROM land".query[Int].rows)
          .getOrElse(fail("land count read"))
          .headOption
          .getOrElse(0)
        assert(landCount > 0, s"the land seed inserted $landCount rows")
        val polity = record(
          ref = "3001",
          id = "geonames_3001",
          label = "Zzsea",
          kind = "polity",
          geom = Some(polygonGeom)
        )
        val _ = service.beginImport(geonames, GazetteerService.LoadApply.Apply)
        val imported = service.importBatch(geonames, version, Vector(polity), GazetteerService.LoadApply.Apply)
        assert(imported.isRight, imported.toString)
        val clipped = database.transactor
          .read(sql"SELECT geom_clipped IS NOT NULL FROM places WHERE id = ${"geonames_3001"}".query[Boolean].rows)
          .getOrElse(fail("clipped read"))
          .headOption
          .getOrElse(false)
        assert(clipped, "the trigger clipped the polity's geometry to the land")
        val extent = database.transactor
          .read(
            sql"SELECT count(*)::int FROM place_footprints WHERE place_id = ${"geonames_3001"} AND role = 'extent'"
              .query[Int]
              .rows
          )
          .getOrElse(fail("footprint read"))
          .headOption
          .getOrElse(0)
        assertEquals(extent, 1, "the places_sync_extent_footprint trigger synced the extent footprint")
        assertEquals(service.reclip().map(Gazetteer.Count.rawOf), Right(1L))
      }
    }
