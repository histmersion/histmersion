package com.histmersion
package domain.research.articles

import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.paging.Paging
import domain.library.Citekey
import util.identity.{Origin, Record}

import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}

final class ListingSuite extends FunSuite:
  private def at: Instant = Instant.parse("2026-12-12T10:00:00Z")

  private def article(
      slug: Slug,
      title: Article.Title,
      kind: Article.Kind,
      summary: Option[Article.Summary],
      body: Article.Body
  ): Article = Article(
    slug = slug,
    uid = Id.v7[Record](at, Id.Random(high = 5L, low = 1L)),
    title = title,
    kind = kind,
    body = body,
    summary = summary,
    tags = Vector.empty,
    regions = Vector.empty,
    period = None,
    filter = None,
    reasons = Map.empty,
    creator = Creator.Manual(Creator.Part.Unrecorded),
    origin = Id.v7[Origin](at, Id.Random(high = 5L, low = 2L)),
    created = None,
    updated = Article.Time.of(Clock.fixed(at, ZoneOffset.UTC))
  )

  private def walls: Article = article(
    Slug("zr_walls"),
    Article.Title("The Walls of Zrtown"),
    Article.Kind.Concept,
    Some(Article.Summary("When the walls rose")),
    Article.Body("The walls rose [[zralpha1990_walls]].")
  )

  private def harbour: Article = article(
    Slug("zr_harbour"),
    Article.Title("The harbour myth"),
    Article.Kind.Myth,
    None,
    Article.Body("A hero [[zrbeta2001_harbour]]; see [[zr_walls]] for the walls.")
  )

  private def query(
      kind: Option[Article.Kind] = None,
      text: Option[Listing.Text] = None,
      title: Option[Listing.TitlePart] = None,
      citing: Option[Set[Citekey]] = None
  ): Listing.Query =
    Listing.Query(kind = kind, text = text, title = title, citing = citing, page = Paging.first(Paging.Size(10)))

  test("a text's terms are its folded words, without quotes, exclusions and joining words"):
    assertEquals(
      Listing.Text("\"Sea Peoples\" -tin OR zr-walls and Gods").terms,
      Vector(
        Listing.Token("sea"),
        Listing.Token("peoples"),
        Listing.Token("zr"),
        Listing.Token("walls"),
        Listing.Token("gods")
      )
    )
    assertEquals(Listing.Text.stated(Listing.Text("   ")), None)
    assertEquals(Listing.Text.stated(Listing.Text(" walls ")), Some(Listing.Text("walls")))

  test("a text matches when every term is a word of the article, or the whole text is in its title"):
    assertEquals(Listing.Text("walls rose").matches(walls), true)
    assertEquals(Listing.Text("rise").matches(walls), false)
    assertEquals(Listing.Text("walls of zr").matches(walls), true)
    assertEquals(Listing.Text("Zrtow").matches(walls), true)
    assertEquals(Listing.Text("hero").matches(walls), false)

  test("a text's rank weighs a title word ten, a summary word four and a body word two tenths"):
    assertEquals(Listing.Text("walls").rank(walls), Listing.Rank(1.8))
    assertEquals(Listing.Text("walls").rank(harbour), Listing.Rank(0.4))
    assertEquals(Listing.Text("hero").rank(walls), Listing.Rank(0.0))

  test("a title part is a substring of the title in any case"):
    assertEquals(Listing.TitlePart("WALLS OF").matches(walls.title), true)
    assertEquals(Listing.TitlePart("walls zr").matches(walls.title), false)
    assertEquals(Listing.TitlePart.stated(Listing.TitlePart("  ")), None)

  test("an asked kind is trimmed and lower-cased; a word no kind names is a kind of its own; blank is none"):
    assertEquals(Listing.kind(Article.Kind.Word(" Myth ")), Some(Article.Kind.Myth))
    assertEquals(Listing.kind(Article.Kind.Word("Myths")), Some(Article.Kind.Other(Article.Kind.Word("myths"))))
    assertEquals(Listing.kind(Article.Kind.Word("")), None)

  test("a query selects by kind, title, text and the citekeys an article cites, all of them"):
    val cites = Vector(Citekey("zralpha1990_walls"))
    assertEquals(query().selects(walls, cites), true)
    assertEquals(query(kind = Some(Article.Kind.Myth)).selects(walls, cites), false)
    assertEquals(query(title = Some(Listing.TitlePart("zrtown"))).selects(walls, cites), true)
    assertEquals(query(citing = Some(Set(Citekey("zralpha1990_walls")))).selects(walls, cites), true)
    assertEquals(query(citing = Some(Set(Citekey("zrbeta2001_harbour")))).selects(walls, cites), false)
    assertEquals(query(citing = Some(Set.empty)).selects(walls, cites), false)

  test("the order is kind then title by code point then slug, or rank first when a text is asked"):
    val upper = article(Slug("b_upper"), Article.Title("Zebra"), Article.Kind.Concept, None, Article.Body("x"))
    val lower = article(Slug("a_lower"), Article.Title("apple"), Article.Kind.Concept, None, Article.Body("x"))
    val tie = article(Slug("a_tie"), Article.Title("Zebra"), Article.Kind.Concept, None, Article.Body("x"))
    val plain = query()
    assertEquals(
      Vector(harbour, lower, upper, walls, tie).map(plain.ranked).sorted(using plain.ordering).map(_.article.slug),
      Vector(Slug("zr_walls"), Slug("a_tie"), Slug("b_upper"), Slug("a_lower"), Slug("zr_harbour"))
    )
    val texted = query(text = Some(Listing.Text("walls")))
    assertEquals(
      Vector(harbour, walls).map(texted.ranked).sorted(using texted.ordering).map(_.article.slug),
      Vector(Slug("zr_walls"), Slug("zr_harbour"))
    )

  test("kinds are tallied by count, most first, then by their word"):
    assertEquals(
      Listing.Tally.of(Vector(Article.Kind.Myth, Article.Kind.Concept, Article.Kind.Myth, Article.Kind.Index)),
      Vector(
        Listing.Tally(Article.Kind.Myth, Listing.Count(2)),
        Listing.Tally(Article.Kind.Concept, Listing.Count(1)),
        Listing.Tally(Article.Kind.Index, Listing.Count(1))
      )
    )
