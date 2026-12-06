package com.histmersion.api.library.search

import com.histmersion.api.kernel.time.Year
import com.histmersion.api.library.Citekey
import com.histmersion.api.library.sources.Source
import com.histmersion.kernel.boundary.text.Show.shown
import munit.FunSuite

final class SearchMarkdownSuite extends FunSuite:
  private def kings: Search.Listed = Search.Listed(
    citekey = Citekey("zqgamma1975_kings"),
    title = Source.Title("Kings of Zqland"),
    year = None,
    status = Source.Status.Superseded,
    topics = Vector.empty,
    regions = Vector.empty,
    periodStart = Some(Year(-1600L)),
    periodEnd = Some(Year(-1400L)),
    summary = None,
    snippet = None,
    matchedHeading = None,
    doi = None,
    authors = Vector.empty
  )

  test("nothing found says so"):
    val none = Search.Found.of(total = Search.Count(0), hits = Vector.empty, offset = Search.Count(0))
    assertEquals(SearchMarkdown.found(none).shown, "_No matching sources._")
    assertEquals(SearchMarkdown.listed(Vector.empty).shown, "_No matching sources._")

  test("the whole set is headed by its count, without a footer; a source without a year is n.d."):
    val all = Search.Found.of(
      total = Search.Count(1),
      hits = Vector(Search.Hit(source = kings, matched = Vector.empty, why = Vector.empty)),
      offset = Search.Count(0)
    )
    assertEquals(all.next, None)
    assertEquals(
      SearchMarkdown.found(all).shown,
      "### 1 source(s)\n\n- **zqgamma1975_kings** — Kings of Zqland\n  _n.d. · superseded · 1600 BCE–1400 BCE_"
    )
    assertEquals(
      SearchMarkdown.listed(Vector(kings)).shown,
      "### 1 result(s)\n\n- **zqgamma1975_kings** — Kings of Zqland\n  _n.d. · superseded · 1600 BCE–1400 BCE_"
    )

  test("the last page names no next offset"):
    val last = Search.Found.of(
      total = Search.Count(2),
      hits = Vector(Search.Hit(source = kings, matched = Vector.empty, why = Vector.empty)),
      offset = Search.Count(1)
    )
    assertEquals(last.next, None)
    assert(SearchMarkdown.found(last).shown.endsWith("_showing 2–2 of 2 — full set: limit=2_"))
