package com.histmersion
package config.library

import domain.kernel.paging.Paging
import domain.kernel.time.Year
import domain.library.checks.Check
import domain.library.citations.Cited
import domain.library.search.{Histogram, Search}
import domain.library.sources.{Body, Passages, Source}

import munit.FunSuite
import org.ekrich.config.ConfigFactory

final class LibraryConfigSuite extends FunSuite:
  private val written =
    """histmersion { limits {
      |  search = 20
      |  max-page = 500
      |  snippet-chars = 240
      |  findings = 4000
      |  passages { limit = 10, max-limit = 50, context = 600, max-context = 3000, max-matches = 10000,
      |    regex-timeout-ms = 2000 }
      |  graph { depth = 2, max-depth = 4 }
      |  full-text-chars = 60000
      |  chunk-chars = 4000
      |  reindex-chars = 2000000
      |} }""".stripMargin

  test("histmersion.limits.reindex-chars reads as the body characters one run of the checks' re-cut takes"):
    assertEquals(
      LibraryConfig.settings(ConfigFactory.parseString(written)).map(_.reindexChars),
      Right(Check.Budget(2000000L))
    )

  test("histmersion.lint.suggestions reads as how many closest citekeys a dangling edge is offered"):
    assertEquals(
      LibraryConfig.checks(ConfigFactory.parseString("histmersion { lint { max-items = 50, suggestions = 3 } }")),
      Right(LibraryConfig.Lint(Check.Suggestions(3)))
    )

  test("histmersion.limits.full-text-chars reads as the most of a body one view shows"):
    assertEquals(
      LibraryConfig.settings(ConfigFactory.parseString(written)).map(_.fullTextChars),
      Right(Body.Length(60000))
    )

  test("histmersion.limits.chunk-chars reads as the most a stored chunk of a body holds"):
    assertEquals(
      LibraryConfig.settings(ConfigFactory.parseString(written)).map(_.chunkChars),
      Right(Body.Length(4000))
    )

  test("histmersion.limits.passages reads as the passages' limits, field by field"):
    assertEquals(
      LibraryConfig.settings(ConfigFactory.parseString(written)).map(_.limits),
      Right(
        Passages.Limits(
          shown = Passages.Count(10),
          maxShown = Passages.Count(50),
          context = Body.Length(600),
          maxContext = Body.Length(3000),
          maxMatches = Passages.Count(10000),
          time = Passages.Millis(2000L)
        )
      )
    )

  test("histmersion.limits.graph reads as the graph's depth when none is asked and the deepest one may ask"):
    assertEquals(
      LibraryConfig.settings(ConfigFactory.parseString(written)).map(_.graph),
      Right(LibraryConfig.Graph(depth = Cited.Graph.Depth(2), maxDepth = Cited.Graph.Depth(4)))
    )

  test("histmersion.ui.doi-resolver reads as the address a source page's DOI link starts with"):
    assertEquals(
      LibraryConfig.pages(ConfigFactory.parseString("histmersion { ui { doi-resolver = \"https://doi.org/\" } }")),
      Right(LibraryConfig.Pages(Source.Doi.Resolver("https://doi.org/")))
    )

  test("search settings provide the page, cap, snippet and findings limits"):
    assertEquals(
      LibraryConfig.settings(ConfigFactory.parseString(written)).map(_.searching),
      Right(
        Search.Limits(
          page = Paging.Size(20),
          most = Paging.Size(500),
          snippet = Search.SnippetChars(240),
          points = Search.Points(4000)
        )
      )
    )

  test("a block without the graph's keys is refused under them"):
    LibraryConfig.settings(
      ConfigFactory.parseString("histmersion { limits { passages { limit = 10 } } }")
    ) match
      case Left(refused) => assert(refused.getMessage.contains("graph"), refused.getMessage)
      case Right(read)   => fail(read.toString)

  test("histmersion.ui's time span, max-buckets, tree-depth and tree-samples read as the histogram's limits"):
    val ui =
      """histmersion { ui {
        |  time { min = -12000, max = 2026, default-from = -3500, default-to = -500 }
        |  max-buckets = 2000
        |  tree-depth = 2
        |  tree-samples = 3
        |} }""".stripMargin
    assertEquals(
      LibraryConfig.timeline(ConfigFactory.parseString(ui)),
      Right(
        Histogram.Limits(
          window = Histogram.Window(
            earliest = Year(-12000L),
            latest = Year(2026L),
            from = Year(-3500L),
            to = Year(-500L)
          ),
          most = Histogram.Count(2000),
          depth = Histogram.Depth(2),
          samples = Histogram.Samples(3)
        )
      )
    )
    assert(LibraryConfig.timeline(ConfigFactory.parseString("histmersion { ui { time { min = 0 } } }")).isLeft)
