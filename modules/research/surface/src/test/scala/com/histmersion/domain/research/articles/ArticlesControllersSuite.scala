package com.histmersion
package domain.research.articles

import api.library.Citekey as WireCitekey
import api.research.articles.{
  Article as WireArticle,
  Backlink as WireBacklink,
  Pairing as WirePairing,
  Slug as WireSlug
}
import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.library.{Citekey, LibraryState}
import domain.library.citations.{Articles, CitationService, Cited}
import domain.library.sources.{ArticleMentions, Body, Passages, Put, Source, SourceService}
import util.identity.{Ids, Origin, Record}

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}
import java.util.Random
import java.util.concurrent.atomic.AtomicReference

final class ArticlesControllersSuite extends FunSuite:
  private def clock: Clock = Clock.fixed(Instant.parse("2026-12-06T10:00:00Z"), ZoneOffset.UTC)
  private def origin: Id[Origin] = Id.v7[Origin](clock.instant(), Id.Random(high = 4L, low = 40L))

  private def sources: SourceService = SourceService.InMemory(
    AtomicReference(LibraryState.empty),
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
      ids = Ids(clock, Random(11)),
      origin = origin
    )
  )

  private def put(title: Source.Title): Put = Put(
    title = title,
    authors = Vector(Source.Author("Zrauthor, Ann")),
    doi = None,
    year = None,
    venue = None,
    status = Some(Source.Status.Current),
    topics = Vector.empty,
    regions = Vector.empty,
    tags = Vector.empty,
    period = None,
    summary = None,
    body = None,
    notes = None,
    citedBy = None,
    influential = None,
    provenance = None,
    calibre = None,
    findings = Vector.empty,
    edges = Vector.empty
  )

  private def walls: Article = written(Slug("walls"), Article.Title("The walls"), 1L)
  private def index: Article = written(Slug("index"), Article.Title("An index"), 2L)

  private def written(slug: Slug, title: Article.Title, low: Long): Article = Article(
    slug = slug,
    uid = Id.v7[Record](clock.instant(), Id.Random(high = 4L, low = low)),
    title = title,
    kind = Article.Kind.Concept,
    body = Article.Body("A reading."),
    summary = None,
    tags = Vector.empty,
    regions = Vector.empty,
    period = None,
    filter = None,
    reasons = Map.empty,
    creator = Creator.unrecorded,
    origin = origin,
    created = None,
    updated = Article.Time.of(clock)
  )

  private def articles: ArticleService = ArticleService.InMemory(
    AtomicReference(
      ResearchState(
        articles = Map(walls.slug -> walls, index.slug -> index),
        aliases = Map(Slug("former-walls") -> walls.slug),
        links = Set(
          Article.Link(walls.slug, Article.Link.Kind.Source, Article.Target("zralpha1990_walls")),
          Article.Link(walls.slug, Article.Link.Kind.Source, Article.Target("zrmissing2000_x")),
          Article.Link(walls.slug, Article.Link.Kind.Source, Article.Target("Not A Citekey")),
          Article.Link(walls.slug, Article.Link.Kind.Article, Article.Target("index")),
          Article.Link(walls.slug, Article.Link.Kind.Article, Article.Target("walls")),
          Article.Link(index.slug, Article.Link.Kind.Article, Article.Target("walls"))
        ),
        critiques = Vector.empty,
        versions = Vector.empty,
        issued = None
      )
    )
  )

  test("cited pairs each source target with the library's record, dangling and unshaped targets with none"):
    val library = sources
    given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
    val alpha = library
      .put(Citekey("zralpha1990_walls"), put(Source.Title("The Walls of Zrtown")), Creator.unrecorded)
      .getOrElse(fail("alpha"))
    val cited = ArticlesControllers(articles, library).cited(Slug("walls"))
    assertEquals(
      cited,
      Right(
        Vector(
          Article.Cited(Article.Target("Not A Citekey"), None),
          Article.Cited(Article.Target("zralpha1990_walls"), Some(alpha)),
          Article.Cited(Article.Target("zrmissing2000_x"), None)
        )
      )
    )
    assertEquals(ArticlesControllers(articles, library).cited(Slug("absent")), Right(Vector.empty))

  test("a renamed source's records are not the article's target: cited matches the stored citekey only"):
    val library = sources
    given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
    val _ = library
      .put(Citekey("zralpha1990_walls"), put(Source.Title("The Walls of Zrtown")), Creator.unrecorded)
      .getOrElse(fail("alpha"))
    val _ = library
      .rename(Citekey("zralpha1990_walls"), Citekey("zralpha1991_walls"), Creator.unrecorded)
      .getOrElse(fail("rename"))
    val cited = ArticlesControllers(articles, library).cited(Slug("walls"))
    assertEquals(cited.map(_.map(_.source)), Right(Vector(None, None, None)))

  test("the source-enriched view follows case and former slugs, with article backlinks and cited records"):
    val library = sources
    given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
    val alpha = library
      .put(Citekey("zralpha1990_walls"), put(Source.Title("The Walls of Zrtown")), Creator.unrecorded)
      .getOrElse(fail("alpha"))
    val noting = library
      .put(
        Citekey("zrnotes2001_walls"),
        put(Source.Title("Notes on walls")).modify(_.notes).setTo(Some(Source.Notes("See [[walls|the walls]]."))),
        Creator.unrecorded
      )
      .getOrElse(fail("noting"))
    val controllers = ArticlesControllers(articles, library)
    val expected = Article.View(
      article = walls,
      backlinks = Vector(Article.Backlink(index.slug, index.title)),
      noted = Vector(ArticleMentions.Noting(noting.citekey, noting.title)),
      cited = Vector(
        Article.Cited(Article.Target("Not A Citekey"), None),
        Article.Cited(Article.Target("zralpha1990_walls"), Some(alpha)),
        Article.Cited(Article.Target("zrmissing2000_x"), None)
      )
    )
    assertEquals(controllers.view(Slug.Asked(" WALLS ")), Right(expected))
    assertEquals(controllers.view(Slug.Asked("former-walls")), Right(expected))
    assertEquals(
      controllers.view(Slug.Asked("absent")).left.map(_.toVector),
      Left(Vector(Article.Problem.Missing(Slug("absent"))))
    )
    assertEquals(
      controllers.view(Slug.Asked("no slug!")).left.map(_.toVector),
      Left(Vector(ArticlesControllers.Problem.Malformed(Slug.typeName)))
    )

  test("source articles check the source through the library and refuse a malformed or unknown citekey"):
    val library = sources
    given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
    val _ = library
      .put(Citekey("zralpha1990_walls"), put(Source.Title("The Walls of Zrtown")), Creator.unrecorded)
      .getOrElse(fail("alpha"))
    val controllers = ArticlesControllers(articles, library)
    assertEquals(
      controllers.sourceArticles(WireCitekey("zralpha1990_walls")),
      Right(
        Vector(WireBacklink(WireBacklink.Id("walls"), WireBacklink.Referrer.Article, WireArticle.Title("The walls")))
      )
    )
    assertEquals(
      controllers.sourceArticles(WireCitekey("zrnone2000_x")).left.map(_.toVector),
      Left(Vector(Source.Problem.Missing(Citekey("zrnone2000_x"))))
    )
    assertEquals(
      controllers.sourceArticles(WireCitekey("Not A Citekey")).left.map(_.toVector),
      Left(Vector(ArticlesControllers.Problem.Malformed(Citekey.typeName)))
    )

  test("the checklist and the pairing are read by former slug and refuse a malformed or unknown one"):
    val library = sources
    val critiques = CritiqueControllers(
      articles,
      CritiqueService.InMemory(
        CritiqueService.Site(
          articles = articles,
          sources = library,
          citations = CitationService.InMemory(
            AtomicReference(LibraryState.empty),
            CitationService.Site(
              sources = library,
              articles = Articles.none,
              depth = Cited.Graph.Depth(2),
              deepest = Cited.Graph.Depth(4)
            )
          )
        )
      )
    )
    assertEquals(critiques.checklist(WireSlug("former-walls")), Right(Vector.empty))
    assertEquals(critiques.pairing(WireSlug("walls")), Right(WirePairing(Vector.empty)))
    assertEquals(
      critiques.pairing(WireSlug("absent")).left.map(_.toVector),
      Left(Vector(Article.Problem.Missing(Slug("absent"))))
    )
    assertEquals(
      critiques.checklist(WireSlug("no slug!")).left.map(_.toVector),
      Left(Vector(ArticlesControllers.Problem.Malformed(Slug.typeName)))
    )
