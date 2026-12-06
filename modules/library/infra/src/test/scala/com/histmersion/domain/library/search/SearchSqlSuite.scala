package com.histmersion.domain.library.search

import com.augustnagro.magnum.{sql, Frag}
import com.histmersion.domain.catalogue.places.Place
import com.histmersion.domain.kernel.geo.{Latitude, Longitude}
import com.histmersion.domain.kernel.paging.Paging
import com.histmersion.domain.kernel.time.Year
import com.histmersion.domain.library.Citekey
import com.histmersion.domain.library.sources.Source
import com.histmersion.util.database.{Instance, TestDatabase}
import com.histmersion.util.database.Sql.rows
import munit.FunSuite

final class SearchSqlSuite extends FunSuite:
  private def blank: Filter = Filter.everything

  private def box(west: Longitude, east: Longitude): Option[Filter.Box] =
    Some(Filter.Box(west = west, south = Latitude(-25.0), east = east, north = Latitude(42.0)))

  private def shaped(
      words: Option[Filter.Words],
      years: Filter.Bounds,
      span: Filter.Bounds,
      within: Option[Filter.Box],
      order: Filter.Sort
  ): Filter = Filter(
    words = words,
    title = None,
    tags = Vector.empty,
    authors = Vector.empty,
    places = Vector.empty,
    topics = Vector.empty,
    statuses = Vector.empty,
    years = years,
    span = span,
    box = within,
    sort = order
  )

  private def criteria: Vector[(String, Filter)] =
    val words = Some(Filter.Words("tin -islands \"sea peoples\" or kings"))
    Vector(
      "empty" -> blank,
      "words" -> shaped(
        words = words,
        years = Filter.Bounds.open,
        span = Filter.Bounds.open,
        within = None,
        order = Filter.Sort.Relevance
      ),
      "everything" -> Filter(
        words = words,
        title = Some(Filter.TitlePart("50%_walls")),
        tags = Vector(Filter.Tag("zq-trade"), Filter.Tag("zq-oracle")),
        authors = Vector(Filter.AuthorPart("zq#author"), Filter.AuthorPart("bo")),
        places = Vector(Filter.PlaceWord("zq_land"), Filter.PlaceWord("Zqcove"), Filter.PlaceWord("Anatolia")),
        topics = Vector(Filter.Topic("bronze age")),
        statuses = Vector(Source.Status.Contested, Source.Status.Superseded),
        years = Filter.Bounds(lower = Some(Year(1980L)), upper = None),
        span = Filter.Bounds(lower = Some(Year(-1500L)), upper = Some(Year(-1200L))),
        box = box(west = Longitude(170.0), east = Longitude(-170.0)),
        sort = Filter.Sort.Relevance
      )
    ) ++ Filter.Sort.values.toVector.flatMap(order =>
      Vector(
        s"sort ${order.toString}" -> shaped(
          words = None,
          years = Filter.Bounds(lower = None, upper = Some(Year(2000L))),
          span = Filter.Bounds.open,
          within = box(west = Longitude(30.0), east = Longitude(40.0)),
          order = order
        ),
        s"sort ${order.toString} with words" -> shaped(
          words = words,
          years = Filter.Bounds.open,
          span = Filter.Bounds(lower = None, upper = Some(Year(-1000L))),
          within = None,
          order = order
        )
      )
    )

  private def scopes: Vector[Search.Scope] = Vector(
    Search.Scope(Map.empty),
    Search.Scope(
      Map(
        Filter.PlaceWord("zq_land") -> Search.Reach.Within(
          label = Place.Label("Zqland"),
          ids = Vector(Place.Id("zq_land"), Place.Id("zq_tell"))
        ),
        Filter.PlaceWord("Zqcove") -> Search.Reach.Named(Vector(Place.Id("zq_cove"))),
        Filter.PlaceWord("Anatolia") -> Search.Reach.Named(Vector.empty)
      )
    )
  )

  private def statements(filter: Filter, scope: Search.Scope): Vector[(String, Frag)] =
    val normal = Filter.normalised(filter)
    Vector(
      "listed" -> PostgresSearchRepository
        .listed(normal, scope, Paging(size = Paging.Size(20), from = Paging.Offset(40))),
      "counted" -> PostgresSearchRepository.counted(normal, scope),
      "spotted" -> PostgresSearchRepository
        .spotted(normal, scope, Paging(size = Paging.Size(20), from = Paging.Offset(40))),
      "spotCount" -> PostgresSearchRepository.spotCount(normal, scope)
    ) ++ Facet.Field.values.toVector.map(field =>
      s"facets ${field.toString}" -> PostgresSearchRepository.faceted(
        Facet.Asked(field = field, prefix = Some(Facet.Prefix("zq_")), filter = normal, size = Paging.Size(5)),
        scope,
        Vector(Place(id = Place.Id("zq_tell"), label = Place.Label("Zqtell"), provenance = Place.Provenance.Curated))
      )
    ) ++ Histogram.Unit.values.toVector.map(unit =>
      s"periods ${unit.toString}" -> PostgresSearchRepository.spanned(
        unit,
        normal.spanning(Filter.Bounds(lower = Some(Year(-1700L)), upper = Some(Year(-1100L)))),
        scope
      )
    ) ++ Histogram.Unit.values.toVector.map(unit =>
      s"tree rows ${unit.toString}" -> PostgresSearchRepository.grown(
        unit,
        normal.spanning(Filter.Bounds(lower = Some(Year(-1700L)), upper = Some(Year(-1100L)))),
        scope
      )
    ) ++ normal.words.toVector.map(words =>
      "snippets" -> PostgresSearchRepository.snippets(
        words,
        Search.SnippetWords(40),
        Vector(Citekey("zqalpha1990_tell"))
      )
    )

  test("every statement a filter builds is planned by Postgres on the migrated schema"):
    TestDatabase.scratch("searchsql") { settings =>
      TestDatabase.opened(settings, Instance.Holder("search-sql-suite")) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        val refused = for
          (name, filter) <- criteria
          scope <- scopes
          (statement, frag) <- statements(filter, scope)
          planned = database.transactor.read(sql"EXPLAIN $frag".query[String].rows)
          if planned.fold(_ => true, _.isEmpty)
        yield s"$name · $statement · ${scope.places.size.toString} places: ${planned.toString}"
        assertEquals(refused, Vector.empty)
      }
    }

  test("the findings' order ends with the finding's id, their key"):
    val unordered = for
      (name, filter) <- criteria
      scope <- scopes
      text = PostgresSearchRepository
        .spotted(Filter.normalised(filter), scope, Paging(size = Paging.Size(20), from = Paging.Offset(0)))
        .sqlString
      if !text.contains("ORDER BY lower(f.period) NULLS LAST, f.citekey, f.id LIMIT")
    yield s"$name: $text"
    assertEquals(unordered, Vector.empty)

  test("a listing's order ends with the citekey, the sources' key, whatever the sort"):
    val unordered = for
      (name, filter) <- criteria
      text = PostgresSearchRepository.ordered(Filter.normalised(filter)).sqlString
      if !text.trim.endsWith("s.citekey")
    yield s"$name: $text"
    assertEquals(unordered, Vector.empty)

  test("the tree's rows come in the listing's order, ending with the citekey, whatever the sort"):
    val unordered = for
      (name, filter) <- criteria
      unit <- Histogram.Unit.values.toVector
      text = PostgresSearchRepository.grown(unit, Filter.normalised(filter), Search.Scope(Map.empty)).sqlString
      if !text.trim.endsWith("s.citekey")
    yield s"$name · ${unit.toString}: $text"
    assertEquals(unordered, Vector.empty)
