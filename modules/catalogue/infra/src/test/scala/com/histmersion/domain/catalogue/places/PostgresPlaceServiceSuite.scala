package com.histmersion
package domain.catalogue.places

import domain.catalogue.gazetteer.{GazetteerService, PostgresGazetteerRepository}
import domain.kernel.time.Year
import kernel.boundary.db.NewtypeDb.given
import util.database.{Database, Instance, SourcePlacesLaw, TestDatabase}
import util.database.Sql.{rows, written}

import com.augustnagro.magnum.sql

final class PostgresPlaceServiceSuite extends PlaceServiceContract:
  private def application: Instance.Holder = Instance.Holder("place-service-suite")

  test("rematerialisation retains every placeholder sharing one resolved name and period"):
    TestDatabase.scratch("catalogue_shared_name") { settings =>
      TestDatabase.opened(settings, application) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        seed(database)
        val answer = database.transactor.write {
          val _ = sql"""INSERT INTO findings (id, citekey, claim, region_name, geom, period, creator)
              SELECT f.id, 'zzsrc', 'a shared region', 'Zzland', ST_PointOnSurface(p.geom),
                     '[-1300,-1289)'::int8range, '{"kind": "unattributed", "surface": "rest"}'
              FROM unnest(ARRAY['zz_shared_1','zz_shared_2']) AS f(id) CROSS JOIN places p WHERE p.id=$landId""".update.written
          PostgresGazetteerRepository().materialisePlaces(Vector(landId), GazetteerService.ToleranceKm(10.0))
        }
        assertEquals(answer, Right(()))
        assertEquals(
          database.transactor.read(
            sql"SELECT finding_id FROM finding_places WHERE place_id=$landId ORDER BY finding_id COLLATE \"C\""
              .query[String]
              .rows
          ),
          Right(Vector("zz_shared_1", "zz_shared_2"))
        )
      }
    }

  private def seed(database: Database): Unit =
    val seeded = database.transactor.write(
      Right {
        val landGeom = """{"type":"Polygon","coordinates":[[[30,36],[40,36],[40,42],[30,42],[30,36]]]}"""
        val hillGeom = """{"type":"Point","coordinates":[34.6,40]}"""
        val _ = sql"""INSERT INTO places (id, label, kind, geom, period, dataset, creator)
                    VALUES ($landId, 'Zzland', 'region', ST_SetSRID(ST_GeomFromGeoJSON($landGeom), 4326), '[-2000,-999)'::int8range, 'local', '{"kind": "unattributed", "surface": "rest"}')""".update.written
        val _ = sql"""INSERT INTO places (id, label, kind, geom, period, dataset, creator)
                    VALUES ($hillId, 'Zzhill', 'site', ST_SetSRID(ST_GeomFromGeoJSON($hillGeom), 4326), '[-1650,-1179)'::int8range, 'local', '{"kind": "unattributed", "surface": "rest"}')""".update.written
        val _ = sql"DELETE FROM place_footprints WHERE role = 'extent'".update.written
        val _ =
          sql"INSERT INTO place_names (place_id, name, lang, period, manual) VALUES ($landId, 'Zzland', 'en', '(,)', false)".update.written
        val _ =
          sql"INSERT INTO place_names (place_id, name, lang, period, manual) VALUES ($landId, 'Zzlandia', 'la', '(,)', false)".update.written
        val _ =
          sql"INSERT INTO place_names (place_id, name, lang, period, manual) VALUES ($hillId, 'Zzhill', 'en', '(,)', false)".update.written
        val _ =
          sql"INSERT INTO place_names (place_id, name, lang, period, manual) VALUES ($hillId, 'Zzhill Höyük', 'tr', '(,)', true)".update.written
        val _ =
          sql"INSERT INTO place_relations (child_id, parent_id, kind, period) VALUES ($hillId, $landId, 'part_of', '(,)')".update.written
        val _ = sql"INSERT INTO place_aliases (alias, place_id) VALUES ($oldHillId, $hillId)".update.written
        val _ = sql"INSERT INTO place_aliases (alias, place_id) VALUES ($takenId, $landId)".update.written
        val _ =
          sql"INSERT INTO place_removals (id, label, reason) VALUES ($goneId, 'Zzgone', 'a test removal')".update.written
        val dupGeom = """{"type":"Point","coordinates":[37.21,38.11]}"""
        val _ =
          sql"""INSERT INTO places (id, label, kind, geom, period, dataset, creator)
                VALUES ($dupId, 'Zzduplicate', 'site', ST_SetSRID(ST_GeomFromGeoJSON($dupGeom), 4326), '[-1500,-1299)'::int8range, 'local', '{"kind": "unattributed", "surface": "rest"}')""".update.written
        val _ = sql"""INSERT INTO place_footprints (id, place_id, role, geom, period, certainty)
                    VALUES (101, $hillId, 'extent', ST_SetSRID(ST_GeomFromGeoJSON($hillGeom), 4326), '[-1650,-1179)'::int8range, 'approximate')""".update.written
        val _ =
          sql"""INSERT INTO place_overrides (place_id, kind, period, reason, source_kind, source_period, source_start_unknown, creator)
                    VALUES ($hillId, 'site', '[-1650,-1179)'::int8range, 'a test override', 'site', '(,)', false, '{"kind": "unattributed", "surface": "rest"}')""".update.written
        val _ =
          sql"INSERT INTO place_links (place_id, scheme, external_id, relation) VALUES ($hillId, 'wikidata', 'Q42', 'close_match')".update.written
        val _ =
          sql"""INSERT INTO place_types (place_id, type_label, period, citekey)
                    VALUES ($hillId, 'settlement', '[-1650,-1179)'::int8range, NULL)""".update.written
        val _ =
          sql"""INSERT INTO place_descriptions (place_id, lang, text, import_source, import_ref, import_version)
                    VALUES ($hillId, 'en', 'A hilltop site', 'local', 'test', NULL)""".update.written
        val _ =
          sql"""INSERT INTO sources (citekey, title, creator) VALUES ('zzsrc', 'Zz source', '{"kind": "unattributed", "surface": "rest"}')""".update.written
        val _ =
          sql"""INSERT INTO findings (id, citekey, claim, region_name, period, creator) VALUES ('zzf1', 'zzsrc', 'a claim', 'Zzhill', '[-1300,-1289)'::int8range, '{"kind": "unattributed", "surface": "rest"}')""".update.written
        val _ = sql"INSERT INTO finding_places (finding_id, place_id) VALUES ('zzf1', $hillId)".update.written
        val _ = sql"""INSERT INTO events (id, label, kind, not_before, not_after, citekey, place_id, creator)
                    VALUES ('zzev', 'Zz event', 'battle', -1310, -1290, 'zzsrc', $hillId, '{"kind": "unattributed", "surface": "rest"}')""".update.written
        0
      }
    )
    val _ = seeded.getOrElse(fail("seeding failed"))

  protected def withSourceReferrer[A](use: PlaceService => A): A =
    withService(use, referrers = Referrers(Vector(PostgresPlaceSourceReferrer())))

  protected def withService[A](use: PlaceService => A, referrers: Referrers = Referrers.none): A =
    served(extra = Vector.empty, referrers = referrers)(use)

  protected def withPlaces[A](extra: Vector[Place])(use: PlaceService => A): A =
    served(extra = extra, referrers = Referrers.none)(use)

  private def added(database: Database, extra: Vector[Place]): Unit =
    val inserted = database.transactor.write(
      Right(
        extra.map { place =>
          sql"""INSERT INTO places (id, label, kind, import_source, dataset, creator)
                VALUES (${place.id}, ${place.label}, ${place.kind}, ${place.importSource}, 'local',
                        '{"kind": "unattributed", "surface": "rest"}')""".update.written
        }.sum
      )
    )
    assertEquals(inserted, Right(extra.size))

  private def served[A](extra: Vector[Place], referrers: Referrers)(use: PlaceService => A): A =
    TestDatabase.scratch("catalogue_places") { settings =>
      TestDatabase.opened(settings, application) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        seed(database)
        added(database, extra)
        SourcePlacesLaw.held(database)(
          use(
            PlaceService(
              transactor = database.transactor,
              repository = PostgresPlaceRepository(GazetteerService.ToleranceKm(10.0)),
              site = PlaceService.Site(modernFrom = Year(1500L), candidates = PlaceServiceContract.candidates),
              referrers = referrers
            )
          )
        )
      }
    }
