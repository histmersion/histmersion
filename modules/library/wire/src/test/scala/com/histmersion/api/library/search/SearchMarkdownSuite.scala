package com.histmersion
package api.library.search

import api.kernel.time.Year
import api.library.Citekey
import api.library.sources.Source
import kernel.boundary.text.Show.shown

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

  test("brief search omits the detailed sections and a facet heading names the input field"):
    val answer = Search.Found.of(
      total = Search.Count(1),
      hits = Vector(Search.Hit(source = kings, matched = Vector.empty, why = Vector(Search.Reason("tag: kings")))),
      offset = Search.Count(0)
    )
    assertEquals(
      SearchMarkdown.found(answer, Some(Search.Verbose(literal = false))).shown,
      "### 1 source(s)\n\n- **zqgamma1975_kings** — Kings of Zqland  \n  _n.d. · superseded · 1600 BCE–1400 BCE_ — tag: kings"
    )
    val facets = Vector(
      Facet(value = Facet.Value("kings"), count = Facet.Count(1), id = None, contested = Facet.Contested.settled)
    )
    assertEquals(SearchMarkdown.facets(facets, Facet.Field("tags")).shown, "### tags (1)\n\n- kings (1)")

  test("an empty facet list names the field asked, as master's did"):
    assertEquals(SearchMarkdown.facets(Vector.empty, Facet.Field("tags")).shown, "_No tags in the current filter._")
    assertEquals(SearchMarkdown.facets(Vector.empty, Facet.Field("status")).shown, "_No status in the current filter._")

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

  private def grouped(
      tree: Vector[Histogram.Node],
      undated: Histogram.Count = Histogram.Count(0),
      unit: Histogram.Unit = Histogram.Unit("sources"),
      by: Histogram.Axis = Histogram.Axis("region")
  ): Histogram = Histogram(
    from = Year(-1700L),
    to = Year(-1100L),
    bucket = Histogram.Width(10L),
    buckets = Vector.empty,
    by = by,
    unit = unit,
    total = Histogram.Count(2),
    depth = Histogram.Depth(2),
    asOf = Some(Year(-1400L)),
    tree = tree,
    undated = undated
  )

  test("what has no date is said under the histogram, in its unit, and only when there is some"):
    assertEquals(
      Histogram.markdown(grouped(Vector.empty, undated = Histogram.Count(3))).shown,
      "_No sources to group for 1700 BCE → 1100 BCE._\n\n" +
        "_3 sources have no date and cannot be placed in time; they are left out above._"
    )
    assertEquals(
      Histogram
        .markdown(grouped(Vector.empty, undated = Histogram.Count(1), unit = Histogram.Unit("findings")))
        .shown,
      "_No findings to group for 1700 BCE → 1100 BCE._\n\n" +
        "_1 finding has no date and cannot be placed in time; they are left out above._"
    )
    assertEquals(
      Histogram
        .markdown(
          grouped(
            Vector.empty,
            undated = Histogram.Count(2),
            unit = Histogram.Unit("starts"),
            by = Histogram.Axis.time
          )
        )
        .shown,
      "_No time buckets for 1700 BCE → 1100 BCE._\n\n" +
        "_2 sources have no date and cannot be placed in time; they are left out above._"
    )
    assertEquals(Histogram.markdown(grouped(Vector.empty)).shown, "_No sources to group for 1700 BCE → 1100 BCE._")

  test("a tree is an indented list under its axes and window, with places, periods, overlaps and samples"):
    val sample = Histogram.Node.Sample(citekey = Citekey("zqgamma1975_kings"), title = Source.Title("Kings of Zqland"))
    val years = Histogram.Node.years(
      start = Year(-1400L),
      end = Year(-1391L),
      count = Histogram.Count(1),
      overlap = Histogram.Count(0),
      children = Vector.empty,
      samples = Vector(sample)
    )
    assertEquals(years.key, Histogram.Node.Key("time:-1400:-1391"))
    assertEquals(years.label, Histogram.Node.Label("1400 BCE–1391 BCE"))
    val land = Histogram.Node(
      label = Histogram.Node.Label("Zqland"),
      key = Histogram.Node.Key("zq_land"),
      kind = Histogram.Node.Kind.region,
      start = Some(Year(-2000L)),
      end = Some(Year(-1000L)),
      placeId = Some(Histogram.Node.PlaceId("zq_land")),
      count = Histogram.Count(2),
      overlap = Histogram.Count(1),
      contested = Facet.Contested.contested,
      alsoUnder = Vector.empty,
      children = Vector(years),
      samples = Vector.empty
    )
    val unlocated = Histogram.Node.unlocated(count = Histogram.Count(1), samples = Vector(sample))
    assertEquals(
      Histogram.markdown(grouped(Vector(land, unlocated))).shown,
      "### sources by region · 1700 BCE → 1100 BCE · as of 1400 BCE\n\n" +
        "- **Zqland** (contested) `zq_land` — 2 sources · 1 in more than one period · 2000 BCE–1000 BCE\n" +
        "  - **1400 BCE–1391 BCE** — 1 sources\n" +
        "    - zqgamma1975_kings — Kings of Zqland\n" +
        "- **unlocated** — 1 sources\n" +
        "  - zqgamma1975_kings — Kings of Zqland\n\n" +
        "_Counts are non-additive: each source is counted in every bucket it overlaps, so children never sum to " +
        "their parent — \"N in more than one …\" is how many are double-counted._"
    )
    assertEquals(
      Histogram.markdown(grouped(Vector.empty)).shown,
      "_No sources to group for 1700 BCE → 1100 BCE._"
    )
