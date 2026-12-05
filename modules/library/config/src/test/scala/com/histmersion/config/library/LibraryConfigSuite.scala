package com.histmersion.config.library

import com.histmersion.domain.kernel.paging.Paging
import com.histmersion.domain.library.citations.Cited
import com.histmersion.domain.library.search.Search
import com.histmersion.domain.library.sources.{Body, Passages}
import munit.FunSuite
import org.ekrich.config.ConfigFactory

final class LibraryConfigSuite extends FunSuite:
  private val written =
    """histmersion { limits {
      |  search = 20
      |  max-page = 500
      |  snippet-chars = 240
      |  passages { limit = 10, max-limit = 50, context = 600, max-context = 3000, max-matches = 10000,
      |    regex-timeout-ms = 2000 }
      |  graph { depth = 2, max-depth = 4 }
      |  full-text-chars = 60000
      |} }""".stripMargin

  test("histmersion.limits.full-text-chars reads as the most of a body one view shows"):
    assertEquals(
      LibraryConfig.settings(ConfigFactory.parseString(written)).map(_.fullTextChars),
      Right(Body.Length(60000))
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

  test("histmersion.limits.search, max-page and snippet-chars read as the search's page, cap and snippet length"):
    assertEquals(
      LibraryConfig.settings(ConfigFactory.parseString(written)).map(_.searching),
      Right(Search.Limits(page = Paging.Size(20), most = Paging.Size(500), snippet = Search.SnippetChars(240)))
    )
    assertEquals(
      LibraryConfig.settings(ConfigFactory.parseString(written)).map(_.searching.snippet.words),
      Right(Search.SnippetWords(40))
    )

  test("a block without the graph's keys is refused under them"):
    LibraryConfig.settings(
      ConfigFactory.parseString("histmersion { limits { passages { limit = 10 } } }")
    ) match
      case Left(refused) => assert(refused.getMessage.contains("graph"), refused.getMessage)
      case Right(read)   => fail(read.toString)
