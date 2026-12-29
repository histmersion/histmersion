package com.histmersion
package domain.library.search

import domain.catalogue.places.Place
import domain.kernel.geo.{Latitude, Longitude}
import domain.kernel.paging.Paging
import domain.kernel.time.Year
import domain.library.Citekey
import domain.library.sources.Source
import util.database.{Instance, TestDatabase}
import util.database.Sql.rows

import com.augustnagro.magnum.{sql, Frag}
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
    goal = None,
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
        goal = None,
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
    ),
    Search.Scope(
      Map.empty,
      Search.Chunks.Read(
        Vector(
          Search.Chunk(
            citekey = Citekey("zqalpha1990_tell"),
            ord = Search.Ord("3"),
            rank = Search.Rank("0.1"),
            top = Search.Rank("0.25")
          )
        )
      )
    )
  )

  test("a filter's words read the chunks only when the service has not read them already"):
    val read = scopes.last
    val unread = for
      (name, filter) <- criteria.filter((_, filter) => filter.words.isDefined)
      (statement, frag) <- statements(filter, read)
      text = frag.sqlString
      if text.contains("ts_rank_cd(c.tsv") || text.contains("ts_rank_cd(tsv") ||
        (statement != "snippets" && text.contains("source_chunks"))
    yield s"$name · $statement: $text"
    assertEquals(unread, Vector.empty)
    val ranked = for
      (name, filter) <- criteria.filter((_, filter) => filter.words.isDefined)
      (statement, frag) <- statements(filter, scopes.head)
      if statement == "listed" && !frag.sqlString.contains("source_chunks")
    yield s"$name: ${frag.sqlString}"
    assertEquals(ranked, Vector.empty)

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
      s"facets ${field.toString}" -> PostgresSearchRepository.faceted(field, normal, scope)
    ) ++ Histogram.Unit.values.toVector.map(unit =>
      s"periods ${unit.toString}" -> PostgresSearchRepository.spanned(
        unit,
        normal.spanning(Filter.Bounds(lower = Some(Year(-1700L)), upper = Some(Year(-1100L)))),
        scope
      )
    ) ++ Histogram.Unit.values.toVector.flatMap(unit =>
      Tree.Places.values.toVector.map(places =>
        s"tree rows ${unit.toString} ${places.toString}" -> PostgresSearchRepository.grown(
          unit,
          normal.spanning(Filter.Bounds(lower = Some(Year(-1700L)), upper = Some(Year(-1100L)))),
          scope,
          places
        )
      )
    ) ++ normal.words.toVector.map(words =>
      "snippets" -> PostgresSearchRepository.snippets(
        words,
        Search.SnippetWords(40),
        Vector(Citekey("zqalpha1990_tell")),
        scope.chunks
      )
    )

  test("every statement a filter builds is planned by Postgres on the migrated schema"):
    TestDatabase.scratch("searchsql") { settings =>
      TestDatabase.opened(settings, Instance.Holder("search-sql-suite")) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        val refused = criteria.flatMap { criterion =>
          scopes.flatMap { scope =>
            statements(criterion._2, scope).flatMap { statement =>
              val planned = database.transactor.read(sql"EXPLAIN ${statement._2}".query[String].rows)
              Option.when(planned.fold(_ => true, _.isEmpty))(
                s"${criterion._1} · ${statement._1} · ${scope.places.size.toString} places: ${planned.toString}"
              )
            }
          }
        }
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

  test("the tree's rows come in the listing's order, ending with their key, whatever the sort"):
    val unordered = for
      (name, filter) <- criteria
      unit <- Histogram.Unit.values.toVector
      places <- Tree.Places.values.toVector
      text = PostgresSearchRepository
        .grown(unit, Filter.normalised(filter), Search.Scope(Map.empty), places)
        .sqlString
        .trim
      key = unit match
        case Histogram.Unit.Findings                        => "(?s).*s\\.citekey,\\s+f\\.id COLLATE \"C\""
        case Histogram.Unit.Sources | Histogram.Unit.Starts => "(?s).*s\\.citekey"
      if !text.matches(key)
    yield s"$name · ${unit.toString} · ${places.toString}: $text"
    assertEquals(unordered, Vector.empty)

  test("the tree's rows read the places of their findings only for a regional grouping"):
    val read = for
      (name, filter) <- criteria.filter((_, filter) => filter.places.isEmpty)
      unit <- Histogram.Unit.values.toVector
      text = PostgresSearchRepository
        .grown(unit, Filter.normalised(filter), Search.Scope(Map.empty), Tree.Places.Omitted)
        .sqlString
      if text.contains("finding_places")
    yield s"$name · ${unit.toString}: $text"
    assertEquals(read, Vector.empty)
    assertEquals(
      Histogram.Grouping.values.toVector.map(grouping => grouping -> Tree.Places.of(grouping)),
      Vector(
        Histogram.Grouping.Time -> Tree.Places.Omitted,
        Histogram.Grouping.Region -> Tree.Places.Listed,
        Histogram.Grouping.TimeRegion -> Tree.Places.Listed,
        Histogram.Grouping.RegionTime -> Tree.Places.Listed
      )
    )

  test("the places facet counts the stored labels of the chosen sources' places, never their findings' links"):
    val read = for
      (name, filter) <- criteria
      scope <- scopes
      text = PostgresSearchRepository.faceted(Facet.Field.Places, Filter.normalised(filter), scope).sqlString
      valued = text.substring(text.indexOf("valued(citekey, v)"))
      if !valued.contains("source_place_labels") || valued.contains("finding_places")
    yield s"$name: $text"
    assertEquals(read, Vector.empty)

  test("a source's places in a regional tree come from the stored table unless a finding-level criterion narrows them"):
    val wrong = for
      (name, filter) <- criteria
      scope <- scopes
      unit <- Vector(Histogram.Unit.Sources, Histogram.Unit.Starts)
      normal = Filter.normalised(filter)
      text = PostgresSearchRepository.grown(unit, normal, scope, Tree.Places.Listed).sqlString
      stored = text.contains("FROM source_places sp")
      if stored == normal.placeCriteria || stored == text.contains("finding_places")
    yield s"$name · ${unit.toString}: $text"
    assertEquals(wrong, Vector.empty)
