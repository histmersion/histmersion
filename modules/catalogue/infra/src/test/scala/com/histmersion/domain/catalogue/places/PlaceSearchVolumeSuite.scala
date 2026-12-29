package com.histmersion
package domain.catalogue.places

import domain.catalogue.gazetteer.GazetteerService
import domain.kernel.time.Year
import util.database.{Database, Instance, TestDatabase}
import util.database.Sql.{rows, written}

import com.augustnagro.magnum.sql
import munit.FunSuite

final class PlaceSearchVolumeSuite extends FunSuite:
  private def application: Instance.Holder = Instance.Holder("place-search-volume-suite")
  private val places = 400
  private val page = 200
  private val creator = """{"kind": "unattributed", "surface": "rest"}"""
  private val repository = PostgresPlaceRepository(GazetteerService.ToleranceKm(10.0), None)

  private def seed(database: Database): Unit =
    val seeded = database.transactor.write(
      Right {
        val _ = sql"""INSERT INTO places (id, label, kind, creator)
                      SELECT 'zz_place_' || i, 'Zzqplace ' || i, 'settlement', $creator::jsonb
                      FROM generate_series(1, $places) AS i""".update.written
        val _ = sql"""INSERT INTO place_names (place_id, name, lang)
                      SELECT 'zz_place_' || i, 'Zzq name ' || i || ' ' || l, l
                      FROM generate_series(1, $places) AS i CROSS JOIN unnest(ARRAY['en', 'de', 'fr']) AS l""".update.written
        0
      }
    )
    val _ = seeded.getOrElse(fail("seeding failed"))

  test("a page of place hits reads its names in one pass, not one name-index search per hit"):
    TestDatabase.scratch("place_search_volume") { settings =>
      TestDatabase.opened(settings, application) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        seed(database)
        val asked = Place.Search(
          text = Some(Place.Search.Text.lifted("zzq")),
          asOf = None,
          limit = Some(Place.Search.Limit.lifted(page))
        )
        val measured = database.transactor.write {
          val _ = sql"SET LOCAL enable_seqscan = off".update.written
          for
            hits <- repository.search(asked, Year(1500), Place.Search.Candidates(200))
            scans <- sql"""SELECT sum(pg_stat_get_xact_numscans(indexrelid))::bigint FROM pg_index
                           WHERE indrelid = 'place_names'::regclass""".query[Long].rows
          yield (hits.size, hits.forall(_.matchedName.isDefined), scans.headOption.getOrElse(0L))
        }
        val (found, named, scans) = measured.getOrElse(fail("the search failed"))
        assertEquals(found, page)
        assert(named, "every hit names the name it matched")
        assert(scans < 20L, s"a page of $page hits searched the place names' indexes $scans times")
      }
    }
