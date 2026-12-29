package com.histmersion
package domain.library.search

import domain.catalogue.events.Event
import domain.catalogue.places.{CatalogueState, Place, PlaceScopeService}
import domain.kernel.problem.Problems
import domain.kernel.time.Year
import domain.library.Citekey
import util.database.{Instance, SharedState, TestDatabase}
import util.database.Sql.written

import com.augustnagro.magnum.sql
import munit.FunSuite

final class PostgresEventSourceFilterSuite extends FunSuite:
  private def goals: Search.Goals = goal =>
    Right(if goal == Filter.Goal("zz-watch") then Vector(Citekey("filter_b"), Citekey("filter_c")) else Vector.empty)

  private def creator: String = """'{"kind":"unattributed","surface":"rest"}'"""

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
            .read(PostgresEventSourceFilter(goals).sourceKeys(filter.normalized, Place.Scope.empty))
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

  test("the events' sources are the sources the library's search selects for the same facets, goal included"):
    TestDatabase.scratch("event_source_facets") { settings =>
      TestDatabase.opened(settings, Instance.Holder("event-source-facets-suite")) { database =>
        val _ = database.migrate().getOrElse(fail("migration"))
        TestDatabase.scripted(
          suite = "event_source_facets",
          script = s"""INSERT INTO sources (citekey, title, authors, topics, status, year, creator) VALUES
            ('filter_a', 'Walls of Zzhill', '{"Renfrew, Colin"}', '{trade}', 'current', 1972, $creator),
            ('filter_b', 'Ash over the port', '{"Doe, Jane"}', '{trade,volcanism}', 'contested', 1999, $creator),
            ('filter_c', 'A late harbour', '{"Roe, Ann"}', '{volcanism}', 'current', 2015, $creator),
            ('filter_d', 'Undated notes', '{}', '{}', 'unassessed', NULL, $creator);
            INSERT INTO findings (id, citekey, claim, geom, creator) VALUES
            ('filter_a#0', 'filter_a', 'A wall.', ST_SetSRID(ST_MakePoint(35.0, 39.0), 4326), $creator),
            ('filter_b#0', 'filter_b', 'Ash.', ST_SetSRID(ST_MakePoint(25.4, 36.4), 4326), $creator)"""
        )
        val search = SearchService(
          transactor = database.transactor,
          repository = PostgresSearchRepository(),
          site = SearchService.Site(
            places = PlaceScopeService.InMemory(SharedState(CatalogueState.empty)),
            snippet = Search.SnippetWords(10),
            goals = goals
          )
        )
        def keys(filter: Event.Query.Filter): Either[Problems, Option[Vector[Event.Citekey]]] =
          database.transactor.read(PostgresEventSourceFilter(goals).sourceKeys(filter.normalized, Place.Scope.empty))
        def selected(filter: Event.Query.Filter): Either[Problems, Option[Vector[Event.Citekey]]] =
          EventSources
            .filterOf(filter.normalized)
            .flatMap(asked =>
              search
                .selection(asked, Search.Selection.Most(100))
                .map(found => Some(found.sources.map(source => Event.Citekey.lift.carried(source.citekey)).sorted))
            )
        val cases = Vector(
          "status" -> Event.Query.Filter(statuses = Vector(Event.Query.Filter.Status("current"))),
          "author" -> Event.Query.Filter(authors = Vector(Event.Query.Filter.Author("renfrew"))),
          "topic" -> Event.Query.Filter(topics = Vector(Event.Query.Filter.Topic("trade, volcanism"))),
          "years" -> Event.Query
            .Filter(published = Event.Query.Filter.Published(from = Some(Year(1990L)), to = Some(Year(2020L)))),
          "box" -> Event.Query.Filter(box = Event.Query.Area.parse(Event.Query.Area.Raw("20,30,30,40"))),
          "goal" -> Event.Query.Filter(goal = Some(Event.Query.Filter.Goal("zz-watch"))),
          "goal and status" -> Event.Query.Filter(
            goal = Some(Event.Query.Filter.Goal("zz-watch")),
            statuses = Vector(Event.Query.Filter.Status("contested"))
          )
        )
        val (a, b, c) = (Event.Citekey("filter_a"), Event.Citekey("filter_b"), Event.Citekey("filter_c"))
        val expected = Map(
          "status" -> Vector(a, c),
          "author" -> Vector(a),
          "topic" -> Vector(b),
          "years" -> Vector(b, c),
          "box" -> Vector(b),
          "goal" -> Vector(b, c),
          "goal and status" -> Vector(b)
        )
        cases.foreach { (name, filter) =>
          val found = keys(filter)
          assertEquals(found, Right(Some(expected(name))), name)
          assertEquals(found, selected(filter), name)
        }
        assert(
          keys(Event.Query.Filter(statuses = Vector(Event.Query.Filter.Status("forgotten")))).isLeft,
          "an unknown status is refused"
        )
      }
    }
