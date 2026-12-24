package com.histmersion
package domain.library.search

import domain.kernel.paging.Paging
import domain.library.{Citekey, LibraryState}
import domain.library.findings.FindingSeed
import domain.library.sources.SourceSeed
import util.database.{Instance, SourcePlacesLaw, TestDatabase}

import hearth.kindlings.optics.syntax.*

final class PostgresSearchServiceSuite extends SearchServiceContract:
  private def application: Instance.Holder = Instance.Holder("search-service-suite")

  private def creator: String = """{"kind": "unattributed", "surface": "rest"}"""

  private def linked(placed: Vector[Search.Placed]): String =
    val places = SearchServiceContract.catalogue.places.values.toVector
      .sortBy(_.id)
      .map(place =>
        s"('${place.id}', '${place.label}', 'region', ${place.properties.fold("NULL")(json => s"'$json'::jsonb")}, '$creator')"
      )
    val rows = placed.flatMap(one => one.places.map(place => s"('${one.finding.id}', '$place')"))
    val catalogued = s"INSERT INTO places (id, label, kind, properties, creator) VALUES ${places.mkString(", ")}"
    if rows.isEmpty then catalogued
    else s"$catalogued; INSERT INTO finding_places (finding_id, place_id) VALUES ${rows.mkString(", ")}"

  test("a remembered facet and the chunks a filter's words matched are read again once the corpus changes"):
    TestDatabase.scratch("search_remembered", collation = TestDatabase.Collation.Linguistic) { settings =>
      TestDatabase.opened(settings, application) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        val _ = database.transactor
          .write(Right(SourceSeed.written(library) + FindingSeed.written(library)))
          .getOrElse(fail("the seed was refused"))
        val search =
          SearchService(transactor = database.transactor, repository = PostgresSearchRepository(), site = site)
        val statuses = Facet.Asked(Facet.Field.Status, None, Filter.everything, Paging.Size(10))
        def values: Either[?, Vector[Facet.Value]] = search.facets(statuses).map(_.map(_.value))
        val twice = Filter.everything.modify(_.words).setTo(Some(Filter.Words("twice")))
        def matched: Either[?, Vector[Citekey]] =
          search.sources(twice, Paging.first(Paging.Size(9))).map(_.hits.map(_.source.citekey))
        val before = values
        val chunked = matched
        assertEquals(chunked, Right(Vector(Citekey("zqalpha1990_tell"))))
        TestDatabase.scripted(
          suite = "search_remembered",
          script = "UPDATE sources SET status = 'retracted' WHERE citekey = 'zqalpha1990_tell'; " +
            "DELETE FROM source_chunks WHERE citekey = 'zqalpha1990_tell'; " +
            "UPDATE sources SET ocr_markdown = NULL WHERE citekey = 'zqalpha1990_tell'"
        )
        assertNotEquals(values, before)
        assert(values.exists(_.contains(Facet.Value("retracted"))), values.toString)
        assertEquals(matched, Right(Vector.empty))
      }
    }

  protected def withService[A](seeded: LibraryState, placed: Vector[Search.Placed])(use: SearchService => A): A =
    TestDatabase.scratch("search", collation = TestDatabase.Collation.Linguistic) { settings =>
      TestDatabase.opened(settings, application) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        val _ = database.transactor
          .write(Right(SourceSeed.written(seeded) + FindingSeed.written(seeded)))
          .getOrElse(fail("the seed was refused"))
        TestDatabase.scripted(suite = "search", script = linked(placed))
        SourcePlacesLaw.held(database)(
          use(SearchService(transactor = database.transactor, repository = PostgresSearchRepository(), site = site))
        )
      }
    }
