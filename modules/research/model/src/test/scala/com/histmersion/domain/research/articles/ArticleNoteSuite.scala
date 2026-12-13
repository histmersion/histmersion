package com.histmersion
package domain.research.articles

import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}

final class ArticleNoteSuite extends FunSuite:
  test("mtime equality and newer files are fresh; only a strictly older file is stale"):
    val at = Article.Time.of(Clock.fixed(Instant.ofEpochMilli(1000L), ZoneOffset.UTC))
    assertEquals(Article.Note.Mtime(999L).compared(at), Article.Note.Freshness.Stale)
    assertEquals(Article.Note.Mtime(1000L).compared(at), Article.Note.Freshness.Fresh)
    assertEquals(Article.Note.Mtime(1001L).compared(at), Article.Note.Freshness.Fresh)

  test("only the first nonblank line can supply a title"):
    assertEquals(Article.Body("\n # Heading\n\nProse.").title, Some(Article.Title("Heading")))
    assertEquals(Article.Body("Prose.\n\n# Later").title, None)
    assertEquals(Article.Body("# \n").title, None)

  test("a note trims its body and generated sections and separates them with one blank line"):
    assertEquals(
      Article.Body.note(Article.Body(" \n# T\n\nProse. \n"), Some(Article.Body("\n Generated. \n"))),
      Some(Article.Body("# T\n\nProse.\n\nGenerated."))
    )

  test("empty body and generated sections introduce no blank text"):
    assertEquals(Article.Body.note(Article.Body(" \n"), None), None)
    assertEquals(Article.Body.note(Article.Body(" \n"), Some(Article.Body(" \n"))), None)
    assertEquals(Article.Body.note(Article.Body("# T"), Some(Article.Body(" \n"))), Some(Article.Body("# T")))
    assertEquals(
      Article.Body.note(Article.Body(" \n"), Some(Article.Body("Generated."))),
      Some(Article.Body("Generated."))
    )
