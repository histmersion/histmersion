package com.histmersion
package upstreams.jats

import munit.FunSuite

import scala.language.experimental.separationChecking

final class JatsSuite extends FunSuite:
  test("an article after a prolog, a doctype and comments is JATS; anything else is not"):
    assertEquals(
      Jats
        .of(
          "<?xml version=\"1.0\"?>\n<!DOCTYPE article PUBLIC \"-//NLM//DTD JATS\" \"x.dtd\">\n<!-- c -->\n" +
            "<article xmlns:xlink=\"http://www.w3.org/1999/xlink\">"
        )
        .article,
      Jats.Shape.Article
    )
    assertEquals(Jats("<article/>").article, Jats.Shape.Article)
    assertEquals(Jats("<html><article>").article, Jats.Shape.Other)
    assertEquals(Jats("<articles>").article, Jats.Shape.Other)
    assertEquals(Jats("%PDF-1.4").article, Jats.Shape.Other)
