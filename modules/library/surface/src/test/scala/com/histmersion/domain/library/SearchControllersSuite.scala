package com.histmersion
package domain.library

import api.kernel.time.Year as WireYear
import api.library.findings.Finding as WireFinding
import api.library.search.{Facet as WireFacet, Histogram as WireHistogram, Search as Wire, Spot as WireSpot}
import domain.catalogue.places.{CatalogueState, PlaceScopeService}
import domain.kernel.geo.{Latitude, Longitude}
import domain.kernel.paging.Paging
import domain.kernel.problem.Problems
import domain.kernel.time.Year
import domain.library.search.{Facet, Filter, Histogram, Search, SearchService, Spot}
import domain.library.sources.Source
import util.database.SharedState
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.util.concurrent.atomic.AtomicReference

final class SearchControllersSuite extends FunSuite:
  private def controllers: SearchControllers.type = SearchControllers

  private def serving: SearchControllers =
    SearchControllers(
      SearchService.InMemory(
        state = SharedState(LibraryState.empty),
        placed = SharedState(Vector.empty),
        site = SearchService.Site(
          places = PlaceScopeService.InMemory(SharedState(CatalogueState.empty)),
          snippet = Search.SnippetWords(30),
          goals = _ => Right(Vector.empty)
        )
      ),
      Search.Limits(
        page = Paging.Size(20),
        most = Paging.Size(100),
        snippet = Search.SnippetChars(200),
        points = Search.Points(500)
      ),
      timeline
    )

  private def timeline: Histogram.Limits = Histogram.Limits(
    window = Histogram.Window(earliest = Year(-12000L), latest = Year(2026L), from = Year(-3500L), to = Year(-500L)),
    most = Histogram.Count(200),
    depth = Histogram.Depth(2),
    samples = Histogram.Samples(3)
  )

  private def asked: Wire.Asked = Wire.Asked(
    q = Some(Wire.Words("storm")),
    tag = List(Wire.Tag("bronze")),
    author = List(Wire.Author("Doe")),
    place = List(Wire.Place("zz_hill")),
    topic = List(Wire.Topic("war")),
    status = List(Wire.Status("contested")),
    yearFrom = Some(WireYear(1990L)),
    yearTo = Some(WireYear(2000L)),
    from = Some(WireYear(-1400L)),
    to = Some(WireYear(-1200L)),
    minLon = Some(WireFinding.Degrees(30.0)),
    minLat = Some(WireFinding.Degrees(35.0)),
    maxLon = Some(WireFinding.Degrees(40.0)),
    maxLat = Some(WireFinding.Degrees(42.0)),
    sort = Some(Wire.Sort("cited")),
    limit = None,
    offset = None,
    title = Some(Wire.TitlePart("god")),
    goal = Some(Wire.Goal(" bronze-age "))
  )

  test("every field of a search request reaches the filter the service is asked"):
    val parsed = controllers.parsed(asked)
    assertEquals(parsed.map(_.words), Right(Some(Filter.Words("storm"))))
    assertEquals(parsed.map(_.title), Right(Some(Filter.TitlePart("god"))))
    assertEquals(parsed.map(_.tags), Right(Vector(Filter.Tag("bronze"))))
    assertEquals(parsed.map(_.authors), Right(Vector(Filter.AuthorPart("Doe"))))
    assertEquals(parsed.map(_.places), Right(Vector(Filter.PlaceWord("zz_hill"))))
    assertEquals(parsed.map(_.topics), Right(Vector(Filter.Topic("war"))))
    assertEquals(parsed.map(_.statuses), Right(Vector(Source.Status.Contested)))
    assertEquals(parsed.map(_.years), Right(Filter.Bounds(lower = Some(Year(1990L)), upper = Some(Year(2000L)))))
    assertEquals(parsed.map(_.span), Right(Filter.Bounds(lower = Some(Year(-1400L)), upper = Some(Year(-1200L)))))
    assertEquals(
      parsed.map(_.box),
      Right(
        Some(Filter.Box(west = Longitude(30.0), south = Latitude(35.0), east = Longitude(40.0), north = Latitude(42.0)))
      )
    )
    assertEquals(parsed.map(_.sort), Right(Filter.Sort.Cited))
    assertEquals(parsed.map(_.goal), Right(Some(Filter.Goal("bronze-age"))))

  test("a histogram is drawn over the asked window in buckets of the asked width"):
    val window = asked
      .modify(_.from)
      .setTo(Some(WireYear(-1400L)))
      .modify(_.to)
      .setTo(Some(WireYear(-1000L)))
    val drawn = serving.histogram(
      WireHistogram.Asked(
        by = None,
        unit = None,
        filter = Wire.Asked(
          q = None,
          tag = Nil,
          author = Nil,
          place = Nil,
          topic = Nil,
          status = Nil,
          yearFrom = None,
          yearTo = None,
          from = window.from,
          to = window.to,
          minLon = None,
          minLat = None,
          maxLon = None,
          maxLat = None,
          sort = None,
          limit = None,
          offset = None,
          title = None,
          goal = None
        ),
        depth = None,
        asOf = None,
        samples = None,
        size = Some(WireHistogram.Width(50L))
      )
    )
    assertEquals(drawn.map(_.bucket), Right(WireHistogram.Width(50L)))
    assertEquals(drawn.map(_.buckets.size), Right(9))
    assertEquals(drawn.map(_.from), Right(WireYear(-1400L)))

  private def recorded(ask: SearchControllers => Matchable): Vector[Matchable] =
    val seen = AtomicReference(Vector.empty[Matchable])
    val limits = Search.Limits(
      page = Paging.Size(20),
      most = Paging.Size(100),
      snippet = Search.SnippetChars(200),
      points = Search.Points(500)
    )
    val asked = new SearchService:
      def sources(filter: Filter, page: Paging): Either[Problems, Search.Found] =
        val _ = seen.updateAndGet(_ :+ page)
        Right(Search.Found(hits = Vector.empty, total = Paging.Total(0), from = page.from))
      def selection(filter: Filter, most: Search.Selection.Most): Either[Problems, Search.Selection] =
        fail("no selection is asked")
      def membership(filter: Filter, citekeys: Set[Citekey]): Either[Problems, Search.Membership] =
        fail("no membership is asked")
      def spots(filter: Filter, page: Paging): Either[Problems, Paging.Paged[Spot]] =
        val _ = seen.updateAndGet(_ :+ page)
        Right(Paging.Paged(Vector.empty, Paging.Total(0)))
      def facets(asked: Facet.Asked): Either[Problems, Vector[Facet]] =
        val _ = seen.updateAndGet(_ :+ asked)
        Right(Vector.empty)
      def histogram(asked: Histogram.Asked, limits: Histogram.Limits): Either[Problems, Histogram] =
        val _ = seen.updateAndGet(_ :+ asked)
        Left(NonEmptyVector.one(LibraryControllers.Problem.Malformed(Histogram.UnitWord.typeName)))
    val _ = ask(SearchControllers(asked, limits, timeline))
    seen.get()

  private def open: Wire.Asked = Wire.Asked(
    q = None,
    tag = Nil,
    author = Nil,
    place = Nil,
    topic = Nil,
    status = Nil,
    yearFrom = None,
    yearTo = None,
    from = None,
    to = None,
    minLon = None,
    minLat = None,
    maxLon = None,
    maxLat = None,
    sort = None,
    limit = None,
    offset = None,
    title = None,
    goal = None
  )

  test("a search's, a findings page's and a quick search's asked page reach the service"):
    val paged = open.modify(_.limit).setTo(Some(Wire.Count(2))).modify(_.offset).setTo(Some(Wire.Count(3)))
    assertEquals(
      Vector(
        "search" -> recorded(_.sources(paged)),
        "findings" -> recorded(_.spots(WireSpot.Asked(paged, None))),
        "quick" -> recorded(_.quick(Some(Wire.Words("walls")), Some(Wire.Count(1))))
      ),
      Vector(
        "search" -> Vector(Paging(Paging.Size(2), Paging.Offset(3))),
        "findings" -> Vector(Paging(Paging.Size(2), Paging.Offset(3))),
        "quick" -> Vector(Paging(Paging.Size(1), Paging.Offset(0)))
      )
    )

  test("a facet's asked prefix and size reach the service"):
    val asked = recorded(controllers =>
      controllers.facets(
        WireFacet.Asked(
          field = WireFacet.Field("tags"),
          prefix = Some(WireFacet.Prefix("zq-t")),
          filter = open.modify(_.limit).setTo(Some(Wire.Count(1)))
        )
      )
    )
    assertEquals(
      asked.collect { case facet: Facet.Asked => (facet.prefix, facet.size) },
      Vector((Some(Facet.Prefix("zq-t")), Paging.Size(1)))
    )

  test("a histogram's asked depth, samples and edge reach the service"):
    val asked = recorded(controllers =>
      controllers.histogram(
        WireHistogram.Asked(
          by = Some(WireHistogram.Axis("region")),
          unit = None,
          filter = open,
          depth = Some(WireHistogram.Depth(2)),
          asOf = Some(WireYear(-1300L)),
          samples = Some(WireHistogram.Samples(1)),
          size = None
        )
      )
    )
    assertEquals(
      asked.collect { case histogram: Histogram.Asked => (histogram.depth, histogram.samples, histogram.asOf) },
      Vector((Some(Histogram.Depth(2)), Some(Histogram.Samples(1)), Some(Histogram.Edge(-1300L))))
    )

  test("an unknown status or sort is refused, and a box needs all four sides"):
    assert(controllers.parsed(asked.modify(_.status).setTo(List(Wire.Status("nonsense")))).isLeft)
    assert(controllers.parsed(asked.modify(_.sort).setTo(Some(Wire.Sort("nonsense")))).isLeft)
    assertEquals(controllers.parsed(asked.modify(_.minLat).setTo(None)).map(_.box), Right(None))
