package com.histmersion
package domain.research.articles

import domain.catalogue.places.{CatalogueState, PlaceScopeService}
import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.library.LibraryState
import domain.library.citations.{Articles, CitationService, Cited, Edge}
import domain.library.search.{Search, SearchService}
import domain.library.sources.{ArticleMentions, Body, Passages, Source, SourceService}
import util.identity.{Ids, Origin}
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}
import java.util.Random
import java.util.concurrent.atomic.AtomicReference

abstract class CoverageServiceContract extends FunSuite:
  import CoverageWorld.*

  protected def withService[A](research: ResearchState, most: Search.Selection.Most)(
      use: CoverageService => A
  ): A

  private def clock: Clock = Clock.fixed(Instant.parse("2026-12-06T10:00:00Z"), ZoneOffset.UTC)

  private def edge(link: Cited.Graph.Link): Edge =
    Edge(from = link.from, to = link.to, kind = link.kind, creator = Creator.Unknown(job = None), created = None)

  private def library: LibraryState = LibraryState(
    sources = sources.map(source => source.citekey -> source).toMap,
    renamed = Map.empty,
    bodies = Map.empty,
    scans = Map.empty,
    edges = Vector(challenges, refutes, superseded, references).map(edge),
    unresolved = Vector.empty,
    findings = Vector.empty
  )

  protected def site(articles: ArticleService, most: Search.Selection.Most): CoverageService.Site =
    val state = AtomicReference(library)
    val sourced = SourceService.InMemory(
      state,
      SourceService.Site(
        clock = clock,
        passages = Passages.Limits(
          shown = Passages.Count(10),
          maxShown = Passages.Count(50),
          context = Body.Length(600),
          maxContext = Body.Length(3000),
          maxMatches = Passages.Count(10000),
          time = Passages.Millis(2000L)
        ),
        fullText = Body.Length(60000),
        chunk = Body.Length(4000),
        mentions = ArticleMentions.none,
        ids = Ids(clock, Random(3)),
        origin = Id.v7[Origin](clock.instant(), Id.Random(high = 9L, low = 9L))
      )
    )
    CoverageService.Site(
      articles = articles,
      sources = sourced,
      search = SearchService.InMemory(
        state = state,
        placed = AtomicReference(Vector.empty),
        site = SearchService.Site(
          places = PlaceScopeService.InMemory(AtomicReference(CatalogueState.empty)),
          snippet = Search.SnippetWords(30)
        )
      ),
      citations = CitationService.InMemory(
        state,
        CitationService.Site(
          sources = sourced,
          articles = Articles.none,
          depth = Cited.Graph.Depth(2),
          deepest = Cited.Graph.Depth(4)
        )
      ),
      most = most
    )

  private def research: ResearchState =
    ResearchState(
      articles = Map(walls.slug -> walls),
      aliases = Map.empty,
      links = Set.empty,
      critiques = Vector(reason)
    )

  private def cited(source: Source): Critique.Side =
    Critique.Side(source.citekey, Some(source.title), source.year, Critique.Citing.Cited, Critique.Mentions(1))

  test("an article's coverage: the filter's sources against its citations, searches, edges and checklist"):
    withService(research, Search.Selection.Most(1000)) { coverage =>
      assertEquals(
        coverage.of(walls),
        Right(
          Some(
            Coverage(
              slug = walls.slug,
              filter = filter,
              total = Coverage.Count(4),
              checked = Coverage.Count(4),
              cited = Vector(alpha, beta, gamma),
              notUsed = Vector(Coverage.Entry(delta, Some(Article.Rationale("Region-wide; no walls.")))),
              citedOutside = Vector(eps.citekey),
              statuses = Vector(
                Coverage.Tally(Source.Status.Current, Coverage.Count(2)),
                Coverage.Tally(Source.Status.Contested, Coverage.Count(1)),
                Coverage.Tally(Source.Status.Superseded, Coverage.Count(1))
              ),
              edges = Vector(challenges, refutes, superseded),
              searches = Vector(
                Coverage
                  .Search(Article.Filter.Query("harbour"), Coverage.Count(2), Vector(alpha.citekey, beta.citekey)),
                Coverage.Search(Article.Filter.Query("kings of zrland"), Coverage.Count(1), Vector(gamma.citekey))
              ),
              reasons = walls.reasons.toVector.sortBy(_._1).map(Coverage.Reason.apply),
              drift = Vector(
                Coverage.Drift(Coverage.Drift.Kind.ReasonForCited, Vector(Article.Target("zrgamma1975_kings"))),
                Coverage.Drift(Coverage.Drift.Kind.ReasonOutside, Vector(Article.Target("zrzeta2000_gone")))
              ),
              critiques = Vector(
                Critique(
                  src = cited(beta),
                  kinds = Vector(Edge.Kind.Challenges),
                  dst = cited(alpha),
                  state = Critique.State.Addressed,
                  reason = None
                ),
                Critique(
                  src = cited(gamma),
                  kinds = Vector(Edge.Kind.SupersededBy),
                  dst = cited(alpha),
                  state = Critique.State.Open,
                  reason = None
                ),
                Critique(
                  src = cited(gamma),
                  kinds = Vector(Edge.Kind.Refutes),
                  dst = cited(beta),
                  state = Critique.State.Reasoned,
                  reason = Some(reason)
                )
              )
            )
          )
        )
      )
    }

  test("an article that records no filter has no coverage"):
    withService(research, Search.Selection.Most(1000)) { coverage =>
      assertEquals(coverage.of(walls.modify(_.filter).setTo(None)), Right(None))
    }

  test("the cap bounds the sources read, never the counts"):
    withService(research, Search.Selection.Most(2)) { coverage =>
      val found = coverage.of(walls).map(_.map(covered => (covered.total, covered.checked, covered.cited)))
      assertEquals(found, Right(Some((Coverage.Count(4), Coverage.Count(2), Vector(alpha, beta)))))
    }

  test("a stored filter naming an impossible status is refused"):
    withService(research, Search.Selection.Most(1000)) { coverage =>
      val broken = walls.modify(_.filter).setTo(Some(filter.modify(_.status).setTo(Vector(Article.Filter.Status("x")))))
      assertEquals(
        coverage.of(broken),
        Left(NonEmptyVector.one(Coverage.Problem.UnknownStatus(walls.slug, Article.Filter.Status("x"))))
      )
    }

  test("a hand-written Not used section cites nothing, and a body citing nothing has an empty checklist"):
    withService(research, Search.Selection.Most(1000)) { coverage =>
      val bare =
        walls.modify(_.body).setTo(Article.Body("## Not used\n\n[[zralpha1990_walls]] and [[zrbeta2001_harbour]]"))
      val found = coverage.of(bare).map(_.map(covered => (covered.cited, covered.edges, covered.critiques)))
      assertEquals(found, Right(Some((Vector.empty, Vector.empty, Vector.empty))))
      assertEquals(coverage.of(bare).map(_.map(_.total)), Right(Some(Coverage.Count(4))))
    }
