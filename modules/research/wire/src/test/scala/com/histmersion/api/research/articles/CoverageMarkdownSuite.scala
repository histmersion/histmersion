package com.histmersion
package api.research.articles

import api.kernel.Markdown
import api.kernel.time.Year
import api.library.Citekey
import api.library.citations.Edge as WireEdge
import api.library.search.SearchOperations
import api.library.sources.Source as WireSource
import kernel.boundary.text.Show.shown

import munit.FunSuite

final class CoverageMarkdownSuite extends FunSuite:
  private def filter: Coverage.Filter = Coverage.Filter(
    query = Some(Coverage.Filter.Query("bronze_age *walls*")),
    topics = Vector.empty,
    tags = Vector(Coverage.Filter.Tag("zr-oracle")),
    status = Vector.empty,
    places = Vector.empty,
    authors = Vector.empty,
    from = Some(Year(-1200L)),
    to = None,
    extraQueries = Vector.empty
  )

  private def source(citekey: Citekey, status: WireSource.Status): Coverage.Source = Coverage.Source(
    citekey = citekey,
    title = WireSource.Title("A title"),
    year = None,
    status = status,
    authors = Vector.empty
  )

  private def coverage(
      total: Coverage.Count,
      checked: Coverage.Count,
      cited: Vector[Coverage.Source] = Vector.empty,
      notUsed: Vector[Coverage.Entry] = Vector.empty,
      statuses: Vector[Coverage.Tally] = Vector.empty,
      edges: Vector[Coverage.Edge] = Vector.empty,
      drift: Vector[Coverage.Drift] = Vector.empty
  ): Coverage = Coverage(
    slug = Slug("zr_walls"),
    filter = filter,
    filterLine = filter.line,
    total = total,
    checked = checked,
    cited = cited,
    notUsed = notUsed,
    citedOutside = Vector.empty,
    statuses = statuses,
    edges = edges,
    searches = Vector.empty,
    reasons = Vector.empty,
    drift = drift,
    eventLeads = Vector.empty,
    critiques = Vector.empty
  )

  test("the filter's line quotes its words and states its bounds in master's order, in search's argument names"):
    assertEquals(filter.line.shown, "search {q: \"bronze_age *walls*\", tag: [\"zr-oracle\"], from: -1200}")

  test("every argument the filter's line names is one the search operation takes, so an agent can run it again"):
    val everything = Coverage.Filter(
      query = Some(Coverage.Filter.Query("walls")),
      topics = Vector(Coverage.Filter.Topic("trade")),
      tags = Vector(Coverage.Filter.Tag("zr-oracle")),
      status = Vector(Coverage.Filter.Status("current")),
      places = Vector(Coverage.Filter.Place("Troy")),
      authors = Vector(Coverage.Filter.Author("Blegen")),
      from = Some(Year(-1200L)),
      to = Some(Year(-1100L)),
      extraQueries = Vector.empty
    )
    val taken = SearchOperations.command(SearchOperations.Sources).parameters.map(_.name.shown).toSet
    val named = "([A-Za-z]+): ".r.findAllMatchIn(everything.line.shown).map(_.group(1)).toSet
    assertEquals(named, Set("q", "topic", "tag", "status", "place", "author", "from", "to"))
    assertEquals(named -- taken, Set.empty[String])

  test("export encloses the same generated Not used and Method sections in master's markers"):
    val found = coverage(total = Coverage.Count(0), checked = Coverage.Count(0))
    assertEquals(
      Coverage.exported(found).shown,
      "<!-- generated from the article's filter: edits here are not kept -->\n\n" +
        Coverage.sections(found).shown + "\n\n<!-- end of generated sections -->"
    )

  test("a filter that returns nothing says so, and the Method escapes the query's emphasis characters"):
    assertEquals(
      Coverage.sections(coverage(total = Coverage.Count(0), checked = Coverage.Count(0))),
      Markdown(
        "## Not used\n\n_The filter returns no source._\n\n_Method: search {q: \"bronze\\_age \\*walls\\*\", tag: [\"zr-oracle\"], from: -1200} → 0; no challenges, refutes, updates or superseded_by edge touches a cited source (not evidence of agreement)._"
      )
    )

  test("a capped selection says how many were checked and how many were not"):
    val a = source(Citekey("a1990_x"), WireSource.Status.Current)
    val b = source(Citekey("b1991_y"), WireSource.Status.Debunked)
    val capped = coverage(
      total = Coverage.Count(5),
      checked = Coverage.Count(2),
      cited = Vector(a),
      notUsed = Vector(Coverage.Entry(b, None)),
      statuses = Vector(
        Coverage.Tally(WireSource.Status.Current, Coverage.Count(1)),
        Coverage.Tally(WireSource.Status.Debunked, Coverage.Count(1))
      ),
      edges = Vector(Coverage.Edge(from = b.citekey, kind = WireEdge.Kind.Refutes, to = a.citekey)),
      drift = Vector(Coverage.Drift(Coverage.Drift.Kind.Unplaced, Vector(b.citekey)))
    )
    val shown = Coverage.markdown(capped).shown
    assert(shown.contains("→ 5 (1 cited, 1 not used, 3 not checked)"), shown)
    assert(shown.contains("- 1 source neither cited nor given a reason: [[b1991_y]]"), shown)
    assert(
      shown.contains(
        "The filter returns 5 sources; the first 2 (by citekey) were checked. 1 of them is cited above; the other one is listed here with the reason it is left out:\n\n- [[b1991_y]] (debunked) — not yet assessed"
      ),
      shown
    )
    assert(
      shown.contains("statuses of the 2 checked: 1 current, 1 debunked; none contested, superseded or retracted"),
      shown
    )
    assert(shown.contains("disagreement edges touching the cited sources: [[b1991_y]] refutes [[a1990_x]]"), shown)

  test("every source cited: the one source, or all of them"):
    val a = source(Citekey("a1990_x"), WireSource.Status.Current)
    val one = coverage(total = Coverage.Count(1), checked = Coverage.Count(1), cited = Vector(a))
    assert(Coverage.sections(one).shown.contains("_The one source the filter returns is cited above._"))
    val two = coverage(total = Coverage.Count(2), checked = Coverage.Count(2), cited = Vector(a, a))
    assert(Coverage.sections(two).shown.contains("_All 2 sources the filter returns are cited above._"))

  test("reasons group the sources they share, a reason ends as a sentence, unassessed ones come last"):
    val a = source(Citekey("a1990_x"), WireSource.Status.Current)
    val b = source(Citekey("b1991_y"), WireSource.Status.Contested)
    val c = source(Citekey("c1992_z"), WireSource.Status.Current)
    val grouped = coverage(
      total = Coverage.Count(3),
      checked = Coverage.Count(3),
      notUsed = Vector(
        Coverage.Entry(c, Some(Coverage.Rationale("Off topic"))),
        Coverage.Entry(b, None),
        Coverage.Entry(a, Some(Coverage.Rationale("Off topic")))
      )
    )
    assert(
      Coverage
        .sections(grouped)
        .shown
        .contains(
          "None of them is cited above; the other 3 are listed here with the reason each is left out:\n\n- [[a1990_x]], [[c1992_z]] — Off topic.\n- [[b1991_y]] (contested) — not yet assessed"
        )
    )
