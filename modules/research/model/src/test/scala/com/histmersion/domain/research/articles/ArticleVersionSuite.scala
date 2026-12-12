package com.histmersion
package domain.research.articles

import domain.kernel.creator.Creator

import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}

final class ArticleVersionSuite extends FunSuite:
  private def at(text: String): Article.Time = Article.Time.of(Clock.fixed(Instant.parse(text), ZoneOffset.UTC))

  private def saved(id: Article.Version.Id, replaced: Article.Time): Article.Version.Saved =
    Article.Version.Saved(
      id = id,
      version = Article.Version(
        slug = Slug("zr_harbour"),
        body = Article.Body("Old."),
        summary = None,
        updated = at("2026-12-01T10:00:00Z"),
        creator = Creator.Manual(Creator.Part.Unrecorded),
        replaced = replaced
      )
    )

  test("a body's word count splits at whitespace runs after trimming spaces, keeping empty ends, as master's SQL"):
    assertEquals(
      Article
        .Body(
          "## The story\n\nThe harbour was founded by a hero [[zrbeta2001_harbour]]. See [[zr_walls]] for the walls.\n"
        )
        .wordCount,
      Article.Version.WordCount(17)
    )
    assertEquals(Article.Body("  two words  ").wordCount, Article.Version.WordCount(2))
    assertEquals(Article.Body("\nframed\n").wordCount, Article.Version.WordCount(3))
    assertEquals(Article.Body("tab\tand\r\nbreak").wordCount, Article.Version.WordCount(3))
    assertEquals(Article.Body("").wordCount, Article.Version.WordCount(1))
    assertEquals(Article.Body("non breaking").wordCount, Article.Version.WordCount(2))

  test("a summary's preview keeps its first 200 code points, never half a surrogate pair"):
    assertEquals(Article.Summary("short").preview, Article.Summary("short"))
    assertEquals(repeated(Article.Summary("a"), 300).preview, repeated(Article.Summary("a"), 200))
    val smiling = Vector(repeated(Article.Summary("x"), 199), Article.Summary("😀"))
    assertEquals(joined(smiling :+ Article.Summary("tail")).preview, joined(smiling))

  private def joined(parts: Vector[Article.Summary]): Article.Summary =
    Article.Summary.lift.carried(Article.Body.joined(parts.map(Article.Body.lift.carried(_))))

  private def repeated(part: Article.Summary, times: Int): Article.Summary = joined(Vector.fill(times)(part))

  test("version ids are issued from one, each after the last"):
    assertEquals(Article.Version.Id.after(None), Article.Version.Id(1L))
    assertEquals(Article.Version.Id.after(Some(Article.Version.Id(41L))), Article.Version.Id(42L))

  test("the newest saved version comes first; at one time the later id comes first"):
    val older = saved(id = Article.Version.Id(9L), replaced = at("2026-12-02T10:00:00Z"))
    val tiedFirst = saved(id = Article.Version.Id(3L), replaced = at("2026-12-03T10:00:00Z"))
    val tiedLast = saved(id = Article.Version.Id(7L), replaced = at("2026-12-03T10:00:00Z"))
    assertEquals(
      Vector(older, tiedFirst, tiedLast).sorted(using Article.Version.Saved.newestFirst),
      Vector(tiedLast, tiedFirst, older)
    )
    assertEquals(Article.Version.Most(2).first(Vector(tiedLast, tiedFirst, older)), Vector(tiedLast, tiedFirst))
    assertEquals(Article.Version.Most(0).first(Vector(older)), Vector.empty)
