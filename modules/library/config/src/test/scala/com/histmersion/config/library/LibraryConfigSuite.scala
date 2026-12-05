package com.histmersion.config.library

import com.histmersion.domain.kernel.paging.Paging
import com.histmersion.domain.library.citations.Cited
import com.histmersion.domain.kernel.time.Year
import com.histmersion.domain.library.search.{Histogram, Search}
import com.histmersion.domain.library.sources.{Body, Passages}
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

  test(
    "histmersion.limits.search, max-page, snippet-chars and findings read as the search's page, cap, snippet length " +
      "and map points"
  ):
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

  test("the map feed's page: the cap when none is asked, the asked size under both caps, the map's points last"):
    val limits = Search.Limits(
      page = Paging.Size(20),
      most = Paging.Size(500),
      snippet = Search.SnippetChars(240),
      points = Search.Points(300)
    )
    assertEquals(limits.feed(limit = None, from = None), Paging.first(Paging.Size(300)))
    assertEquals(limits.feed(limit = Some(Paging.Asked(2)), from = Some(Paging.Asked(4))).size, Paging.Size(2))
    assertEquals(limits.feed(limit = Some(Paging.Asked(400)), from = None).size, Paging.Size(300))
    assertEquals(limits.feed(limit = Some(Paging.Asked(0)), from = None).size, Paging.Size(300))
    val roomy = Search.Limits(
      page = Paging.Size(20),
      most = Paging.Size(500),
      snippet = Search.SnippetChars(240),
      points = Search.Points(4000)
    )
    assertEquals(roomy.feed(limit = None, from = None).size, Paging.Size(500))
    assertEquals(roomy.feed(limit = Some(Paging.Asked(5000)), from = None).size, Paging.Size(500))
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
