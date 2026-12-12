package com.histmersion
package domain.research.articles

import munit.FunSuite

final class ArticleNoteSuite extends FunSuite:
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
