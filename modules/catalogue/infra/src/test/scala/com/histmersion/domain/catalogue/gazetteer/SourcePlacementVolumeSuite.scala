package com.histmersion
package domain.catalogue.gazetteer

import domain.kernel.entity.Id
import util.database.{Database, Instance, SourcePlacesLaw, TestDatabase}
import util.database.Sql.{rows, written}
import util.identity.Record

import com.augustnagro.magnum.sql
import munit.FunSuite

import java.util.UUID

final class SourcePlacementVolumeSuite extends FunSuite:
  private def application: Instance.Holder = Instance.Holder("source-placement-volume-suite")
  private val others = 4000
  private val target = Id.of[Record](UUID(1L, 1L))
  private val tolerance = GazetteerService.ToleranceKm(10.0)
  private val creator = """{"kind": "unattributed", "surface": "rest"}"""

  private def seed(database: Database): Unit =
    val seeded = database.transactor.write(
      Right {
        val _ = sql"""INSERT INTO places (id, label, kind, geom, creator)
                      SELECT 'zz_site_' || i, 'Zzsite ' || i, 'settlement',
                             ST_SetSRID(ST_MakePoint(30 + (i % 100) * 0.09, 30 + (i / 100) * 0.09), 4326),
                             $creator::jsonb
                      FROM generate_series(1, $others) AS i""".update.written
        val _ = sql"""INSERT INTO sources (citekey, title, uid, creator)
                      VALUES ('zztarget', 'Zz target', ${UUID(1L, 1L)}, $creator::jsonb),
                             ('zzother', 'Zz other', ${UUID(2L, 2L)}, $creator::jsonb)""".update.written
        val _ = sql"""INSERT INTO findings (id, citekey, claim, region_name, creator)
                      VALUES ('zzt1', 'zztarget', 'a claim', 'Zzsite 7', $creator::jsonb),
                             ('zzt2', 'zztarget', 'a claim', 'Zzsite 8', $creator::jsonb)""".update.written
        val _ = sql"""INSERT INTO findings (id, citekey, claim, region_name, creator)
                      SELECT 'zzo' || i, 'zzother', 'a claim', 'Zzsite ' || i, $creator::jsonb
                      FROM generate_series(1, $others) AS i""".update.written
        0
      }
    )
    val _ = seeded.getOrElse(fail("seeding failed"))

  private def placedOf(database: Database): Vector[String] =
    database.transactor
      .read(
        sql"""SELECT fp.finding_id || ' at ' || fp.place_id FROM finding_places fp
              JOIN findings f ON f.id = fp.finding_id
              WHERE f.citekey = 'zztarget' ORDER BY fp.finding_id COLLATE "C", fp.place_id COLLATE "C""""
          .query[String]
          .rows
      )
      .getOrElse(fail("the placements could not be read"))

  private def withDatabase[A](suite: String)(use: Database => A): A =
    TestDatabase.scratch(suite) { settings =>
      TestDatabase.opened(settings, application) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        seed(database)
        SourcePlacesLaw.held(database)(use(database))
      }
    }

  test("placing one source gives it the places a whole rebuild gives it"):
    withDatabase("source_placement_law") { database =>
      val repository = PostgresGazetteerRepository()
      val placed = database.transactor.write(repository.materialiseSources(Vector(target), tolerance))
      assertEquals(placed, Right(()))
      val alone = placedOf(database)
      assertEquals(alone, Vector("zzt1 at zz_site_7", "zzt2 at zz_site_8"))
      val rebuilt = database.transactor.write(repository.rebuildFindings(tolerance))
      assert(rebuilt.isRight, rebuilt.toString)
      assertEquals(placedOf(database), alone)
    }

  test("placing one source reads the gazetteer for its own names only, however many findings others hold"):
    withDatabase("source_placement_volume") { database =>
      val repository = PostgresGazetteerRepository()
      val started = System.nanoTime()
      val scans = database.transactor.write(
        repository
          .materialiseSources(Vector(target), tolerance)
          .flatMap(_ => sql"""SELECT pg_stat_get_xact_numscans('places_label_key'::regclass)
                                     + pg_stat_get_xact_numscans('place_names_key'::regclass)""".query[Long].rows)
      )
      val elapsed = (System.nanoTime() - started) / 1000000L
      val read = scans.getOrElse(fail("the lookup count could not be read")).headOption.getOrElse(0L)
      assert(read < 50L, s"one source's placement looked $read names up beside $others other findings")
      assert(elapsed < 5000L, s"one source's placement took $elapsed ms beside $others other findings")
    }
