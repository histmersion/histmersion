package com.histmersion.config.library

import com.histmersion.domain.library.checks.Check
import com.histmersion.domain.library.citations.Cited
import com.histmersion.domain.library.sources.{Body, Passages, Source}
import munit.FunSuite
import org.ekrich.config.ConfigFactory

final class LibraryConfigSuite extends FunSuite:
  private val written =
    """histmersion { limits {
      |  search = 20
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

  test("a block without the graph's keys is refused under them"):
    LibraryConfig.settings(
      ConfigFactory.parseString("histmersion { limits { passages { limit = 10 } } }")
    ) match
      case Left(refused) => assert(refused.getMessage.contains("graph"), refused.getMessage)
      case Right(read)   => fail(read.toString)
