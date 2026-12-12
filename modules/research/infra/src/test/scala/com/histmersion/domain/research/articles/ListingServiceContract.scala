package com.histmersion
package domain.research.articles

import domain.kernel.entity.Id
import domain.kernel.paging.Paging
import domain.library.search.{Filter, Search}
import domain.library.sources.Source
import util.identity.Record

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

abstract class ListingServiceContract extends FunSuite:
  protected def withService[A](research: ResearchState)(use: ListingService => A): A

  protected def site(articles: ArticleService): ListingService.Site =
    val library = CoverageWorld.coverageSite(articles, Search.Selection.Most(1000), renamed = Map.empty)
    ListingService.Site(articles = articles, search = library.search)

  private def written(
      slug: Slug,
      title: Article.Title,
      kind: Article.Kind,
      summary: Option[Article.Summary],
      body: Article.Body,
      low: Long
  ): Article =
    CoverageWorld.walls
      .modify(_.slug)
      .setTo(slug)
      .modify(_.title)
      .setTo(title)
      .modify(_.kind)
      .setTo(kind)
      .modify(_.summary)
      .setTo(summary)
      .modify(_.body)
      .setTo(body)
      .modify(_.filter)
      .setTo(None)
      .modify(_.reasons)
      .setTo(Map.empty)
      .modify(_.uid)
      .setTo(Id.v7[Record](ResearchFixture.at, Id.Random(high = 11L, low = low)))

  private def walls: Article = written(
    Slug("zr_walls"),
    Article.Title("The walls of Zrtown"),
    Article.Kind.Concept,
    Some(Article.Summary("When the walls rose")),
    Article.Body("The walls rose [[zralpha1990_walls]]. Walls again."),
    low = 1L
  )
  private def harbour: Article = written(
    Slug("zr_harbour"),
    Article.Title("The harbour myth"),
    Article.Kind.Myth,
    None,
    Article.Body("The harbour was founded by a hero [[zrbeta2001_harbour]]. See [[zr_walls]] for the walls."),
    low = 2L
  )
  private def index: Article = written(
    Slug("zr_index"),
    Article.Title("Zr index"),
    Article.Kind.Index,
    None,
    Article.Body("- [[zr_walls]]"),
    low = 3L
  )
  private def kings: Article = written(
    Slug("zr_kings"),
    Article.Title("Kings of Zrland, a timeline"),
    Article.Kind.Timeline,
    None,
    Article.Body("The kings [[zrgamma1975_kings]]."),
    low = 4L
  )
  private def lost: Article = written(
    Slug("zr_lost"),
    Article.Title("50%_sea lost"),
    Article.Kind.Report,
    None,
    Article.Body("Lost."),
    low = 5L
  )
  private def lookalike: Article = written(
    Slug("zr_lookalike"),
    Article.Title("500 sea"),
    Article.Kind.Report,
    None,
    Article.Body("Alike."),
    low = 6L
  )

  private def articles: Vector[Article] = Vector(walls, harbour, index, kings, lost, lookalike)

  private def corpus: ResearchState = ResearchState(
    articles = articles.map(article => article.slug -> article).toMap,
    aliases = Map.empty,
    links = Set(
      Article.Link(walls.slug, Article.Link.Kind.Source, Article.Target("zralpha1990_walls")),
      Article.Link(harbour.slug, Article.Link.Kind.Source, Article.Target("zrbeta2001_harbour")),
      Article.Link(harbour.slug, Article.Link.Kind.Article, Article.Target("zr_walls")),
      Article.Link(index.slug, Article.Link.Kind.Article, Article.Target("zr_walls")),
      Article.Link(kings.slug, Article.Link.Kind.Source, Article.Target("zrgamma1975_kings")),
      Article.Link(lost.slug, Article.Link.Kind.Source, Article.Target("zreps2020_outside"))
    ),
    critiques = Vector.empty,
    versions = Vector.empty,
    issued = None
  )

  private def everything: Paging = Paging.first(Paging.Size(1000))

  private def asked(
      kind: Option[Article.Kind] = None,
      text: Option[Listing.Text] = None,
      title: Option[Listing.TitlePart] = None,
      sources: Filter = Filter.everything,
      page: Paging = everything
  ): Listing.Asked = Listing.Asked(kind = kind, text = text, title = title, sources = sources, page = page)

  private def selecting(tags: Vector[Filter.Tag], statuses: Vector[Source.Status]): Filter =
    Filter(
      words = None,
      title = None,
      tags = tags,
      authors = Vector.empty,
      places = Vector.empty,
      topics = Vector.empty,
      statuses = statuses,
      years = Filter.Bounds.open,
      span = Filter.Bounds.open,
      box = None,
      sort = Filter.Sort.Relevance
    )

  private def slugs(found: Either[?, Listing]): Vector[Slug] = found.toOption.toVector.flatMap(_.rows.map(_.slug))

  test("without criteria every article is listed by kind, then title, then slug, with its kinds and exact total"):
    withService(corpus) { listings =>
      val found = listings.listed(asked())
      assertEquals(
        slugs(found),
        Vector(
          Slug("zr_walls"),
          Slug("zr_index"),
          Slug("zr_harbour"),
          Slug("zr_lost"),
          Slug("zr_lookalike"),
          Slug("zr_kings")
        )
      )
      assertEquals(found.map(_.total), Right(Paging.Total(6)))
      assertEquals(
        found.map(_.kinds),
        Right(
          Vector(
            Listing.Tally(Article.Kind.Report, Listing.Count(2)),
            Listing.Tally(Article.Kind.Concept, Listing.Count(1)),
            Listing.Tally(Article.Kind.Index, Listing.Count(1)),
            Listing.Tally(Article.Kind.Myth, Listing.Count(1)),
            Listing.Tally(Article.Kind.Timeline, Listing.Count(1))
          )
        )
      )
      assertEquals(found.map(_.rows.headOption), Right(Some(Listing.Row.of(walls))))
    }

  test("titles sort by code point where collations differ, a title tie by slug, and the total ignores the page"):
    withService(ResearchFixture.titled.state) { listings =>
      val order = Vector(
        Slug("t-upper"),
        Slug("t-dash"),
        Slug("t-tie1"),
        Slug("t-tie2"),
        Slug("t-lower"),
        Slug("t-plain"),
        Slug("t-accent"),
        Slug("t-wide"),
        Slug("t-emoji")
      )
      assertEquals(slugs(listings.listed(asked())), order)
      val paged = listings.listed(asked(page = Paging(size = Paging.Size(2), from = Paging.Offset(2))))
      assertEquals(slugs(paged), order.slice(2, 4))
      assertEquals(paged.map(_.total), Right(Paging.Total(9)))
      val past = listings.listed(asked(page = Paging(size = Paging.Size(2), from = Paging.Offset(20))))
      assertEquals(slugs(past), Vector.empty)
      assertEquals(past.map(_.total), Right(Paging.Total(9)))
    }

  test("a kind is matched whatever its case, and kinds count what is selected"):
    withService(corpus) { listings =>
      val myths = listings.listed(asked(kind = Listing.kind(Article.Kind.Word("  MYTH "))))
      assertEquals(slugs(myths), Vector(Slug("zr_harbour")))
      assertEquals(myths.map(_.kinds), Right(Vector(Listing.Tally(Article.Kind.Myth, Listing.Count(1)))))
      assertEquals(slugs(listings.listed(asked(kind = Listing.kind(Article.Kind.Word("unheard"))))), Vector.empty)
      assertEquals(Listing.kind(Article.Kind.Word("  ")), None)
    }

  test("a title part is a substring, any case, with % and _ taken literally"):
    withService(corpus) { listings =>
      assertEquals(slugs(listings.listed(asked(title = Some(Listing.TitlePart("WALLS"))))), Vector(Slug("zr_walls")))
      assertEquals(slugs(listings.listed(asked(title = Some(Listing.TitlePart("50%_s"))))), Vector(Slug("zr_lost")))
      assertEquals(slugs(listings.listed(asked(title = Some(Listing.TitlePart("0_"))))), Vector.empty)
    }

  test("text ranks title over summary over body and finds an unfinished word in a title only"):
    withService(corpus) { listings =>
      val walled = listings.listed(asked(text = Some(Listing.Text("walls"))))
      assertEquals(slugs(walled), Vector(Slug("zr_walls"), Slug("zr_harbour"), Slug("zr_index")))
      assertEquals(walled.map(_.total), Right(Paging.Total(3)))
      assertEquals(slugs(listings.listed(asked(text = Some(Listing.Text("hero"))))), Vector(Slug("zr_harbour")))
      assertEquals(slugs(listings.listed(asked(text = Some(Listing.Text("harb"))))), Vector(Slug("zr_harbour")))
      assertEquals(slugs(listings.listed(asked(text = Some(Listing.Text("rose"))))), Vector(Slug("zr_walls")))
      assertEquals(slugs(listings.listed(asked(text = Some(Listing.Text("nothingness"))))), Vector.empty)
    }

  test("a source filter keeps the articles citing a source it selects, read through the library's membership"):
    withService(corpus) { listings =>
      val oracle = selecting(Vector(Filter.Tag("zr-oracle")), Vector.empty)
      assertEquals(
        slugs(listings.listed(asked(sources = oracle))),
        Vector(Slug("zr_walls"), Slug("zr_harbour"), Slug("zr_kings"))
      )
      val superseded = selecting(Vector.empty, Vector(Source.Status.Superseded))
      val found = listings.listed(asked(sources = superseded))
      assertEquals(slugs(found), Vector(Slug("zr_kings")))
      assertEquals(found.map(_.total), Right(Paging.Total(1)))
      assertEquals(
        slugs(listings.listed(asked(text = Some(Listing.Text("walls")), sources = oracle))),
        Vector(Slug("zr_walls"), Slug("zr_harbour"))
      )
      val nobody = selecting(Vector(Filter.Tag("zr-nobody")), Vector.empty)
      assertEquals(slugs(listings.listed(asked(sources = nobody))), Vector.empty)
    }
