package com.histmersion
package domain.catalogue.places

import domain.catalogue.gazetteer.GazetteerService
import domain.kernel.time.Year
import util.database.{Database, Instance, TestDatabase}
import util.database.Sql.{rows, written}

import com.augustnagro.magnum.sql
import munit.FunSuite

final class PlaceCardVolumeSuite extends FunSuite:
  private def application: Instance.Holder = Instance.Holder("place-card-volume-suite")
  private val parts = 40
  private val creator = """{"kind": "unattributed", "surface": "rest"}"""
  private val repository = PostgresPlaceRepository(GazetteerService.ToleranceKm(10.0), None)

  private def seed(database: Database): Unit =
    val seeded = database.transactor.write(
      Right {
        val _ = sql"""INSERT INTO places (id, label, kind, period, creator)
                      VALUES ('zz_realm', 'Zzrealm', 'polity', '[900,1800)', $creator::jsonb)""".update.written
        val _ = sql"""INSERT INTO places (id, label, kind, period, geom, creator)
                      SELECT 'zz_realm_' || i, 'Zzrealm ' || i, 'polity', int8range(900 + i * 20, 920 + i * 20),
                             ST_SetSRID(ST_Buffer(ST_MakePoint(10 + i * 0.1, 50), 1.0), 4326), $creator::jsonb
                      FROM generate_series(1, $parts) AS i""".update.written
        val _ = sql"""INSERT INTO place_relations (child_id, parent_id, period)
                      SELECT 'zz_realm_' || i, 'zz_realm', int8range(900 + i * 20, 920 + i * 20)
                      FROM generate_series(1, $parts) AS i""".update.written
        0
      }
    )
    val _ = seeded.getOrElse(fail("seeding failed"))

  test("the card of a place without a shape of its own unions its parts' shapes once"):
    TestDatabase.scratch("place_card_volume") { settings =>
      TestDatabase.opened(settings, application) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        seed(database)
        val measured = database.transactor.write {
          val _ = sql"SET LOCAL enable_seqscan = off".update.written
          for
            entry <- repository.get(Place.Id.lifted("zz_realm"), None, Year(1500))
            scans <- sql"SELECT pg_stat_get_xact_numscans('place_relations_parent'::regclass)".query[Long].rows
          yield (
            entry.flatMap(_.geometry).isDefined,
            entry.exists(_.hasBoundary == Place.HasBoundary.Bounded),
            scans.headOption.getOrElse(0L)
          )
        }
        val (shaped, bounded, scans) = measured.getOrElse(fail("the card failed"))
        assert(shaped && bounded, "the card draws the union of its parts")
        assert(scans <= 2L, s"the card read the parts by their parent $scans times: once for the shape, once listed")
      }
    }
