package com.histmersion
package server

import domain.catalogue.events.PostgresEventSourceReferences
import domain.kernel.creator.Creator
import domain.library.Citekey
import domain.library.sources.{Deletion, EventSourceReferrer, PostgresSourceRepository, Rename, Source}
import kernel.boundary.db.NewtypeDb.given
import util.database.{Database, Instance, TestDatabase}
import util.database.Sql.{rows, written}
import util.database.stored.StoredCreator

import com.augustnagro.magnum.sql
import munit.FunSuite

final class PostgresEventSourceReferrerSuite extends FunSuite:
  private def application: Instance.Holder = Instance.Holder("event_source_referrer_suite")

  private val old = Citekey("zqevs2000_old")
  private val other = Citekey("zqevs2001_other")
  private val next = Citekey("zqevs2002_new")

  private def manual: Creator = Creator.Manual(Creator.Part.Unrecorded)

  private def referrer: EventSourceReferrer = EventSourceReferrer(PostgresEventSourceReferences())

  private def seeded(database: Database): Unit =
    val creator = StoredCreator.written(manual)
    val inserted = database.transactor.write(
      Right(
        sql"""INSERT INTO sources (citekey, title, creator) VALUES
              ($old, 'The Old', $creator::jsonb),
              ($other, 'The Other', $creator::jsonb),
              ($next, 'The New', $creator::jsonb)""".update.written +
          sql"""INSERT INTO events (id, label, creator) VALUES
              ('zqevs_war', 'The War', $creator::jsonb), ('zqevs_peace', 'The Peace', $creator::jsonb)""".update.written +
          sql"""INSERT INTO event_datings (event_id, citekey, not_before) VALUES
              ('zqevs_war', $old, -1200), ('zqevs_peace', $old, -1100), ('zqevs_peace', $next, -1100)""".update.written
      )
    )
    assertEquals(inserted, Right(8))

  private def datings(database: Database): Vector[(String, String)] =
    database.transactor
      .read(
        sql"SELECT event_id, citekey FROM event_datings ORDER BY event_id, citekey".query[(String, String)].rows
      )
      .getOrElse(fail("event_datings"))

  private def sourceOf(database: Database, citekey: Citekey): Source =
    database.transactor.read(PostgresSourceRepository().find(citekey)).getOrElse(fail("source")) match
      case Some(found) => found
      case None        => fail("no such source")

  test("a rename moves the datings it can, reports only the tables it changed, and keeps a dating already given"):
    TestDatabase.scratch("event_referrer_rename") { settings =>
      TestDatabase.opened(settings, application) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        seeded(database)
        val rename = Rename.of(from = old, to = next).getOrElse(fail("rename"))
        val renamed =
          database.transactor
            .write(referrer.renamed(rename, rename.shortForms.toSet, manual))
            .getOrElse(fail("renamed"))
        assertEquals(
          renamed.columns.map(c => (c.table, c.rows)),
          Vector((Source.Referrer.Table("event_datings.citekey"), Rename.Count(1)))
        )
        assertEquals(
          datings(database),
          Vector(
            ("zqevs_peace", "zqevs2000_old"),
            ("zqevs_peace", "zqevs2002_new"),
            ("zqevs_war", "zqevs2002_new")
          )
        )
      }
    }

  test("a deletion counts the source's datings and leaves the count out when it has none"):
    TestDatabase.scratch("event_referrer_delete") { settings =>
      TestDatabase.opened(settings, application) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        seeded(database)
        val dated = database.transactor
          .read(referrer.report(sourceOf(database, old), Vector(old), Set.empty))
          .getOrElse(fail("report"))
        assertEquals(dated.counts.map(c => (c.part, c.rows)), Vector((Deletion.Part.EventDatings, Deletion.Rows(2))))
        val undated = database.transactor
          .read(referrer.report(sourceOf(database, other), Vector(other), Set.empty))
          .getOrElse(fail("report"))
        assertEquals(undated.counts, Vector.empty)
        val _ =
          database.transactor.write(referrer.deleting(sourceOf(database, old), Vector(old))).getOrElse(fail("deleting"))
        assertEquals(datings(database), Vector(("zqevs_peace", "zqevs2002_new")))
      }
    }
