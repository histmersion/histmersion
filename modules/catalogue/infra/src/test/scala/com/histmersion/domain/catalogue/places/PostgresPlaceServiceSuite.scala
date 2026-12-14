package com.histmersion
package domain.catalogue.places

import domain.catalogue.gazetteer.GazetteerService
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.time.Year
import kernel.boundary.db.NewtypeDb.given
import util.database.{Database, Instance, TestDatabase}
import util.database.Sql.written

import com.augustnagro.magnum.sql

final class PostgresPlaceServiceSuite extends PlaceServiceContract:
  test("an override rematerialises named findings in its transaction and reset restores them"):
    withService { places =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Creator = Creator.Manual(Creator.Part.Known(Creator.Surface.Rest))
      val changed = places.setOverride(
        hillId,
        Place.OverrideEdit.Put(
          kind = None,
          period = Some((Some(Year(-2000L)), Some(Year(-1900L)))),
          reason = Some(Place.Override.Reason("test the new period")),
          point = None
        )
      )
      assertEquals(
        changed.map(answer =>
          (
            Place.OverrideChanged.Count.rawOf(answer.findingsBefore),
            Place.OverrideChanged.Count.rawOf(answer.findingsAfter),
            Place.OverrideChanged.Count.rawOf(answer.unlocated)
          )
        ),
        Right((1, 0, 1))
      )
      assertEquals(places.counts(hillId).map(counts => Place.Hit.Findings.rawOf(counts.findings)), Right(0))
      val reset = places.setOverride(hillId, Place.OverrideEdit.Reset)
      assertEquals(
        reset.map(answer =>
          (
            Place.OverrideChanged.Count.rawOf(answer.findingsBefore),
            Place.OverrideChanged.Count.rawOf(answer.findingsAfter),
            Place.OverrideChanged.Count.rawOf(answer.unlocated)
          )
        ),
        Right((0, 1, 0))
      )
      assertEquals(places.counts(hillId).map(counts => Place.Hit.Findings.rawOf(counts.findings)), Right(1))
    }

  private def application: Instance.Holder = Instance.Holder("place-service-suite")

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
    TestDatabase.scratch("catalogue_places") { settings =>
      TestDatabase.opened(settings, application) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        seed(database)
        use(
          PlaceService(
            transactor = database.transactor,
            repository = PostgresPlaceRepository(GazetteerService.ToleranceKm(10.0)),
            site = PlaceService.Site(modernFrom = Year(1500L)),
            referrers = referrers
          )
        )
      }
    }
