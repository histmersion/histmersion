package com.histmersion.api.kernel

import munit.FunSuite

final class MarkedSuite extends FunSuite:
  private val sea = "(?i)\\bsea\\w*".r

  private def marked(markup: String): (String, Int) =
    val found = Html.sanitised(markup).marked(sea)
    (found.html.markup, found.marks.count)

  test("the text's hits are wrapped, numbered in document order, and counted"):
    assertEquals(
      marked("<p>sea</p><p>The Sea</p>"),
      ("""<p><mark id="hl1">sea</mark></p><p>The <mark id="hl2">Sea</mark></p>""", 2)
    )

  test("attributes and tag names are never touched"):
    assertEquals(
      marked("""<a href="/source/sea" class="sea">Seas</a>"""),
      ("""<a href="/source/sea" class="sea"><mark id="hl1">Seas</mark></a>""", 1)
    )

  test("an entity is left alone even where a hit would start inside it"):
    val amp = Html.sanitised("<p>A &amp; B</p>").marked("(?i)\\bamp\\w*".r)
    assertEquals((amp.html.markup, amp.marks.count), ("<p>A &amp; B</p>", 0))
    assertEquals(
      marked("<p>sea &amp; Sea</p>"),
      ("""<p><mark id="hl1">sea</mark> &amp; <mark id="hl2">Sea</mark></p>""", 2)
    )

  test("no hit leaves the markup as it was"):
    assertEquals(marked("<p>nothing here</p>"), ("<p>nothing here</p>", 0))

  test("what it adds is markup the cleaner keeps"):
    val (markup, _) = marked("""<p title="sea">sea &amp; Sea <a href="/source/sea">sea</a></p>""")
    assertEquals(Html.sanitised(markup).markup, markup)
