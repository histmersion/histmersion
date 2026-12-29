package com.histmersion
package domain.research.articles

import domain.catalogue.places.{CatalogueState, PlaceScopeService}
import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.time.Year
import domain.library.{Citekey, LibraryState}
import domain.library.citations.{Articles, CitationService, Cited, Edge}
import domain.library.search.{Search, SearchService}
import domain.library.sources.{ArticleMentions, Body, Passages, Source, SourceService}
import kernel.Newtype
import util.database.SharedState
import util.identity.{Ids, Origin, Record}

import io.github.iltotore.iron.constraint.any.Pure

import java.time.{Clock, Instant, LocalDate, ZoneOffset}
import java.util.Random

object CoverageWorld:
  private object Moment extends Newtype[Instant, Pure]:
    def at(text: String): T = carry(Instant.parse(text))

  private object Day extends Newtype[LocalDate, Pure]:
    def of(text: String): T = carry(LocalDate.parse(text))

  private def origin: Id[Origin] = Id.v7[Origin](Instant.parse("2026-12-05T09:00:00Z"), Id.Random(high = 7L, low = 1L))

  def source(
      citekey: Citekey,
      title: Source.Title,
      year: Year,
      status: Source.Status,
      tags: Vector[Source.Tag],
      summary: Option[Source.Summary],
      low: Long
  ): Source = Source(
    citekey = citekey,
    uid = Id.v7[Record](Instant.parse("2026-12-05T09:00:01Z"), Id.Random(high = 7L, low = low)),
    title = title,
    authors = Vector(Source.Author("Zrauthor, Ann")),
    doi = None,
    year = Some(year),
    venue = None,
    status = status,
    topics = Vector.empty,
    regions = Vector.empty,
    tags = tags,
    period = None,
    citedBy = None,
    influential = None,
    summary = summary,
    notes = None,
    provenance = None,
    calibre = None,
    sha256 = None,
    licence = None,
    added = Source.Added.lift.carried(Day.of("2026-11-30")),
    updated = Source.Time.lift.carried(Moment.at("2026-12-01T10:15:30Z")),
    creator = Creator.Manual(Creator.Part.Known(Creator.Surface.Cli)),
    origin = origin
  )

  private def oracle: Vector[Source.Tag] = Vector(Source.Tag("zr-oracle"))

  def alpha: Source = source(
    Citekey("zralpha1990_walls"),
    Source.Title("The Walls of Zrtown"),
    Year(1990L),
    Source.Status.Current,
    oracle,
    summary = Some(Source.Summary("Walls and a harbour.")),
    low = 11L
  )
  def beta: Source = source(
    Citekey("zrbeta2001_harbour"),
    Source.Title("The Harbour of Zrtown"),
    Year(2001L),
    Source.Status.Contested,
    oracle,
    summary = None,
    low = 12L
  )
  def gamma: Source = source(
    Citekey("zrgamma1975_kings"),
    Source.Title("Kings of Zrland"),
    Year(1975L),
    Source.Status.Superseded,
    oracle,
    summary = None,
    low = 13L
  )
  def delta: Source = source(
    Citekey("zrdelta2010_survey"),
    Source.Title("A Survey of Zrland"),
    Year(2010L),
    Source.Status.Current,
    oracle,
    summary = None,
    low = 14L
  )
  def eps: Source = source(
    Citekey("zreps2020_outside"),
    Source.Title("Outside the filter"),
    Year(2020L),
    Source.Status.Current,
    Vector.empty,
    summary = None,
    low = 15L
  )

  def sources: Vector[Source] = Vector(alpha, beta, gamma, delta, eps)

  def link(from: Source, kind: Edge.Kind, to: Source): Cited.Graph.Link =
    Cited.Graph.Link(from = from.citekey, to = to.citekey, kind = kind)

  def challenges: Cited.Graph.Link = link(from = beta, kind = Edge.Kind.Challenges, to = alpha)
  def refutes: Cited.Graph.Link = link(from = gamma, kind = Edge.Kind.Refutes, to = beta)
  def superseded: Cited.Graph.Link = link(from = gamma, kind = Edge.Kind.SupersededBy, to = alpha)
  def references: Cited.Graph.Link = link(from = eps, kind = Edge.Kind.References, to = alpha)

  private def clock: Clock = Clock.fixed(Instant.parse("2026-12-06T10:00:00Z"), ZoneOffset.UTC)

  private def edge(link: Cited.Graph.Link): Edge =
    Edge(from = link.from, to = link.to, kind = link.kind, creator = Creator.Unknown(job = None), created = None)

  private def library(renamed: Map[Citekey, Citekey]): LibraryState = LibraryState(
    sources = sources.map(source => source.citekey -> source).toMap,
    renamed = renamed,
    bodies = Map.empty,
    scans = Map.empty,
    edges = Vector(challenges, refutes, superseded, references).map(edge),
    unresolved = Vector.empty,
    findings = Vector.empty
  )

  def coverageSite(
      articles: ArticleService,
      most: Search.Selection.Most,
      renamed: Map[Citekey, Citekey]
  ): CoverageService.Site =
    val state = SharedState(library(renamed))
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
        placed = SharedState(Vector.empty),
        site = SearchService.Site(
          places = PlaceScopeService.InMemory(SharedState(CatalogueState.empty)),
          snippet = Search.SnippetWords(30),
          goals = _ => Right(Vector.empty)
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

  def critiqueSite(articles: ArticleService, renamed: Map[Citekey, Citekey]): CritiqueService.Site =
    val site = coverageSite(articles, Search.Selection.Most(1000), renamed)
    CritiqueService.Site(articles = site.articles, sources = site.sources, citations = site.citations)

  def filter: Article.Filter = Article.Filter(
    query = None,
    topics = Vector.empty,
    tags = Vector(Article.Tag("zr-oracle")),
    status = Vector.empty,
    places = Vector.empty,
    authors = Vector.empty,
    from = None,
    to = None,
    extraQueries = Vector(Article.Filter.Query("harbour"), Article.Filter.Query("kings of zrland"))
  )

  def body: Article.Body = Article.Body(
    "Walls [[zralpha1990_walls]] were challenged [[zrbeta2001_harbour]].\n\nKings [[zrgamma1975_kings]].\n\nOutside [[zreps2020]].\n\n## Not used\n\n- [[zrdelta2010_survey]] — written by hand"
  )

  def reason: Critique.Reason = Critique.Reason(
    slug = Slug("zr_walls"),
    src = gamma.citekey,
    dst = beta.citekey,
    text = Article.Rationale("The refutation is about trade, not the walls."),
    by = Critique.Setter("person")
  )

  def walls: Article = Article(
    slug = Slug("zr_walls"),
    uid = Id.v7[Record](Instant.parse("2026-12-06T10:00:00Z"), Id.Random(high = 8L, low = 1L)),
    title = Article.Title("The walls of Zrtown"),
    kind = Article.Kind.Concept,
    body = body,
    summary = None,
    tags = Vector.empty,
    regions = Vector.empty,
    period = None,
    filter = Some(filter),
    reasons = Map(
      Article.Target("zrdelta2010_survey") -> Article.Rationale("Region-wide; no walls."),
      Article.Target("zrgamma1975_kings") -> Article.Rationale("Stale: it is cited."),
      Article.Target("zrzeta2000_gone") -> Article.Rationale("No longer selected.")
    ),
    creator = Creator.Manual(Creator.Part.Known(Creator.Surface.Rest)),
    origin = origin,
    created = None,
    updated = Article.Time.lift.carried(Moment.at("2026-12-06T10:00:00Z"))
  )
