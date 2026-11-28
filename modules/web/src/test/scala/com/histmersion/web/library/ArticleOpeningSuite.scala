package com.histmersion
package web.library

import com.histmersion.api.research.Article
import com.histmersion.web.ui.Layout

class ArticleOpeningSuite extends munit.FunSuite:

  final private val TenWords = "word word word word word word word word word word"
  final private val FiftyWords = TenWords + " " + TenWords + " " + TenWords + " " + TenWords + " " + TenWords
  final private val TwoHundredWords = FiftyWords + " " + FiftyWords + " " + FiftyWords + " " + FiftyWords

  test("the first paragraph of prose, past the title, lists and quotations"):
    val body = Article.Body(
      "# The Sea Peoples\n\n- a list\n- of points\n\n> a quotation\n\nThe **Sea Peoples** raided the coast " +
        "[[cline2014_year]], as the [Medinet Habu reliefs](https://example.org) show.\n\n## Next\n\nMore."
    )
    assertEquals(
      ArticleOpening.of(body, Layout.ReadingOpening(600)),
      Some("The Sea Peoples raided the coast, as the Medinet Habu reliefs show.")
    )

  test("a labelled wikilink reads as its label"):
    assertEquals(ArticleOpening.plain("see [[sea-peoples|the raiders]] and `code`"), "see the raiders and code")

  test("a long paragraph is cut at a word, with an ellipsis; no prose at all is none"):
    assertEquals(TwoHundredWords.split(' ').count(_ == "word"), 200)
    val long = Article.Body(TwoHundredWords)
    val cut = ArticleOpening.of(long, Layout.ReadingOpening(50)).get
    assert(cut.endsWith("…") && cut.length <= 51 && !cut.contains("wor…"), cut)
    assertEquals(ArticleOpening.of(Article.Body("# Title\n\n## Only headings"), Layout.ReadingOpening(100)), None)
