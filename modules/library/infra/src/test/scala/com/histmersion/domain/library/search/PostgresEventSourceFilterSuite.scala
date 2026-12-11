package com.histmersion
package domain.library.search

import domain.catalogue.events.Event
import domain.catalogue.places.Place
import util.database.{Instance, TestDatabase}
import util.database.Sql.written

import com.augustnagro.magnum.sql
import munit.FunSuite

final class PostgresEventSourceFilterSuite extends FunSuite:
  test("the event source-set port ignores event titles and combines source criteria"):
    TestDatabase.scratch("event_source_filter") { settings =>
      TestDatabase.opened(settings, Instance.Holder("event-source-filter-suite")) { database =>
        val _ = database.migrate().getOrElse(fail("migration"))
        val seeded = database.transactor.write {
          val _ = sql"""INSERT INTO sources (citekey, title, tags, regions, creator) VALUES
            ('filter_a', 'Battle below the walls', '{oracle,history}', '{Zzhill}', '{"kind":"unattributed","surface":"rest"}'),
            ('filter_b', 'Ash over the port', '{oracle}', '{Zzport}', '{"kind":"unattributed","surface":"rest"}')""".update.written
          Right(())
        }
        assertEquals(seeded, Right(()))
        def keys(filter: Event.Query.Filter): Option[Vector[Event.Citekey]] =
          database.transactor
            .read(PostgresEventSourceFilter().sourceKeys(filter.normalized, Place.Scope.empty))
            .fold(problems => fail(problems.toString), identity)
        assertEquals(keys(Event.Query.Filter(title = Some(Event.Query.Filter.Title("Zzmarch")))), None)
        assertEquals(
          keys(
            Event.Query
              .Filter(title = Some(Event.Query.Filter.Title("burns")), tags = Vector(Event.Query.Filter.Tags("oracle")))
          ),
          Some(Vector(Event.Citekey("filter_a"), Event.Citekey("filter_b")))
        )
        assertEquals(
          keys(Event.Query.Filter(tags = Vector(Event.Query.Filter.Tags("oracle, history")))),
          Some(Vector(Event.Citekey("filter_a")))
        )
        assertEquals(keys(Event.Query.Filter(tags = Vector(Event.Query.Filter.Tags("missing")))), Some(Vector.empty))
        assertEquals(
          keys(Event.Query.Filter(q = Some(Event.Query.Filter.Q("battle")))),
          Some(Vector(Event.Citekey("filter_a")))
        )
        assertEquals(
          keys(Event.Query.Filter(places = Vector(Event.Query.Filter.Places("missing, Zzhill")))),
          Some(Vector(Event.Citekey("filter_a")))
        )
      }
    }
