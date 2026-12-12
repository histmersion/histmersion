package com.histmersion
package domain.research.articles

import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import util.identity.{Origin, Record}

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}

final class ArticleRenameSuite extends FunSuite:
  private def at(text: String): Article.Time = Article.Time.of(Clock.fixed(Instant.parse(text), ZoneOffset.UTC))

  private def walls: Article.Target = Article.Target("zr_walls")
  private def city: Article.Target = Article.Target("zr_city_walls")

  private def rename: Article.Rename =
    Article.Rename.of(from = Slug("zr_walls"), to = Slug("zr_city_walls")).getOrElse(fail("rename"))

  private def article: Article = Article(
    slug = Slug("zr_harbour"),
    uid = Id.v7[Record](Instant.parse("2026-12-01T10:00:00Z"), Id.Random(high = 3L, low = 1L)),
    title = Article.Title("The harbour"),
    kind = Article.Kind.Concept,
    body = Article.Body("See [[zr_walls]]."),
    summary = None,
    tags = Vector.empty,
    regions = Vector.empty,
    period = None,
    filter = None,
    reasons = Map.empty,
    creator = Creator.Manual(Creator.Part.Unrecorded),
    origin = Id.v7[Origin](Instant.parse("2026-12-01T10:00:00Z"), Id.Random(high = 3L, low = 2L)),
    created = None,
    updated = at("2026-12-01T10:00:00Z")
  )

  test("links to the old slug point at the new one, label, anchor and spacing kept; embeds and others stay"):
    val body = Article.Body(
      "[[zr_walls]], [[ZR_Walls|the walls]], [[ zr_walls #gate ]], ![[zr_walls]], [[zr_walls2]], " +
        "\\[\\[zr_walls\\]\\] and zr_walls in prose."
    )
    assertEquals(
      body.retargeted(from = walls, to = city),
      Some(
        Article.Body(
          "[[zr_city_walls]], [[zr_city_walls|the walls]], [[ zr_city_walls #gate ]], ![[zr_walls]], " +
            "[[zr_walls2]], \\[\\[zr_city_walls\\]\\] and zr_walls in prose."
        )
      )
    )
    assertEquals(Article.Body("![[zr_walls]] and zr_walls").retargeted(from = walls, to = city), None)
    assertEquals(
      Article.Body("A $1 [[zr_walls]] \\d").retargeted(from = walls, to = city),
      Some(Article.Body("A $1 [[zr_city_walls]] \\d"))
    )

  test("a renamed article's text: body, summary and a reason keyed by the old slug follow; untouched gives none"):
    val linked = article
      .modify(_.summary)
      .setTo(Some(Article.Summary("Of [[zr_walls]].")))
      .modify(_.reasons)
      .setTo(Map(walls -> Article.Rationale("Why."), Article.Target("zralpha1990_walls") -> Article.Rationale("Not.")))
    assertEquals(
      rename.retexted(linked),
      Some(
        Article.Rename.Text(
          body = Article.Body("See [[zr_city_walls]]."),
          summary = Some(Article.Summary("Of [[zr_city_walls]].")),
          reasons =
            Map(city -> Article.Rationale("Why."), Article.Target("zralpha1990_walls") -> Article.Rationale("Not."))
        )
      )
    )
    val summarised =
      article.modify(_.body).setTo(Article.Body("None.")).modify(_.summary).setTo(Some(Article.Summary("[[zr_walls]]")))
    assertEquals(rename.retexted(summarised).map(_.body), Some(Article.Body("None.")))
    assertEquals(rename.retexted(article.modify(_.body).setTo(Article.Body("zr_walls, unlinked."))), None)

  test("an article mentions a slug in its body, summary or reasons, in any case; a rename to itself is taken"):
    assert(Article.Rename.mentions(Slug("zr_walls"), article.modify(_.body).setTo(Article.Body("ZR_WALLS"))))
    assert(
      Article.Rename.mentions(
        Slug("zr_walls"),
        article.modify(_.body).setTo(Article.Body("none")).modify(_.reasons).setTo(Map(walls -> Article.Rationale("x")))
      )
    )
    assert(!Article.Rename.mentions(Slug("zr_walls"), article.modify(_.body).setTo(Article.Body("zr_wall"))))
    assertEquals(
      Article.Rename.of(from = Slug("zr_walls"), to = Slug("zr_walls")).left.map(_.toVector),
      Left(Vector(Article.Problem.Taken(Slug("zr_walls"))))
    )
    assertEquals(rename.after(Slug("zr_walls")), Slug("zr_city_walls"))
    assertEquals(rename.after(Slug("zr_harbour")), Slug("zr_harbour"))

  test("a retext applies only over the time it read, saving the replaced text as a version"):
    val text = rename.retexted(article).getOrElse(fail("text"))
    val later = at("2026-12-02T10:00:00Z")
    val retext = Article.Rename.Retext(
      slug = article.slug,
      text = text,
      links = Set.empty,
      expected = article.updated,
      at = later
    )
    val manual = Creator.Manual(Creator.Part.Unrecorded)
    assertEquals(
      Article.Rename.Retext.applied(article, retext, manual),
      Right(
        (
          article.modify(_.body).setTo(Article.Body("See [[zr_city_walls]].")).modify(_.updated).setTo(later),
          Article.Version(
            slug = article.slug,
            body = article.body,
            summary = None,
            updated = article.updated,
            creator = manual,
            replaced = later
          )
        )
      )
    )
    assertEquals(
      Article.Rename.Retext.applied(article, retext.modify(_.expected).setTo(later), manual).left.map(_.toVector),
      Left(Vector(Article.Problem.Stale(article.slug, later)))
    )

  test("a new slug is trimmed but never lower-cased: an upper-case or spaced one is refused"):
    assertEquals(Slug.stated(Slug.Asked(" zr_city_walls ")), Right(Slug("zr_city_walls")))
    assert(Slug.stated(Slug.Asked("Bad Slug")).isLeft)
    assert(Slug.stated(Slug.Asked("ZR_CITY")).isLeft)
    assertEquals(Slug.parsed(Slug.Asked("ZR_CITY")), Right(Slug("zr_city")))
