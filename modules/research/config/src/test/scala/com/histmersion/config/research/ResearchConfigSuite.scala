package com.histmersion
package config.research

import domain.library.search.Search
import domain.research.articles.Article

import munit.FunSuite
import org.ekrich.config.ConfigFactory

final class ResearchConfigSuite extends FunSuite:
  private def limits(text: String) =
    ResearchConfig.settings(ConfigFactory.parseString(s"histmersion { limits { $text } }"))

  test("histmersion.limits.coverage-sources reads as the most of a filter's sources one coverage checks"):
    assertEquals(
      limits("coverage-sources = 1000, coverage-reason-chars = 500, search = 20").map(_.coverageSources),
      Right(Search.Selection.Most(1000))
    )

  test("a coverage that checks no source at all is a setting; a negative one is refused"):
    assertEquals(
      limits("coverage-sources = 0, coverage-reason-chars = 500").map(_.coverageSources),
      Right(Search.Selection.Most(0))
    )
    assert(limits("coverage-sources = -1, coverage-reason-chars = 500").isLeft)

  test(
    "histmersion.limits.coverage-reason-chars reads as the longest reason an article gives for leaving a source out"
  ):
    assertEquals(
      limits("coverage-sources = 1000, coverage-reason-chars = 500").map(_.coverageReasonChars),
      Right(Article.Rationale.Chars(500))
    )
    assert(limits("coverage-sources = 1000").isLeft)
