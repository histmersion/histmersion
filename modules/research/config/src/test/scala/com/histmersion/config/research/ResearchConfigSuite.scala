package com.histmersion
package config.research

import domain.library.search.Search
import domain.research.articles.Article

import munit.FunSuite
import org.ekrich.config.ConfigFactory

final class ResearchConfigSuite extends FunSuite:
  private def limits(text: String) =
    ResearchConfig.settings(ConfigFactory.parseString(s"histmersion { limits { $text } }"))

  private def versions: String = "article-versions = 20, article-summary-chars = 80"

  test("histmersion.limits.coverage-sources reads as the most of a filter's sources one coverage checks"):
    assertEquals(
      limits(s"coverage-sources = 1000, coverage-reason-chars = 500, $versions, search = 20").map(_.coverageSources),
      Right(Search.Selection.Most(1000))
    )

  test("a coverage that checks no source at all is a setting; a negative one is refused"):
    assertEquals(
      limits(s"coverage-sources = 0, coverage-reason-chars = 500, $versions").map(_.coverageSources),
      Right(Search.Selection.Most(0))
    )
    assert(limits(s"coverage-sources = -1, coverage-reason-chars = 500, $versions").isLeft)

  test(
    "histmersion.limits.coverage-reason-chars reads as the longest reason an article gives for leaving a source out"
  ):
    assertEquals(
      limits(s"coverage-sources = 1000, coverage-reason-chars = 500, $versions").map(_.coverageReasonChars),
      Right(Article.Rationale.Chars(500))
    )
    assert(limits(s"coverage-sources = 1000, $versions").isLeft)

  test("histmersion.limits.article-versions reads as the most saved versions an article's history lists"):
    val summary = "article-summary-chars = 80"
    assertEquals(
      limits(s"coverage-sources = 1000, coverage-reason-chars = 500, $versions").map(_.articleVersions),
      Right(Article.Version.Most(20))
    )
    assertEquals(
      limits(s"coverage-sources = 1000, coverage-reason-chars = 500, article-versions = 0, $summary")
        .map(_.articleVersions),
      Right(Article.Version.Most(0))
    )
    assert(limits(s"coverage-sources = 1000, coverage-reason-chars = 500, article-versions = -1, $summary").isLeft)
    assert(limits(s"coverage-sources = 1000, coverage-reason-chars = 500, $summary").isLeft)

  test("histmersion.limits.article-summary-chars reads as the shortest summary article-thin-summary lets pass"):
    assertEquals(
      limits(s"coverage-sources = 1000, coverage-reason-chars = 500, $versions").map(_.articleSummaryChars),
      Right(Article.Summary.Chars(80))
    )
    assert(limits("coverage-sources = 1000, coverage-reason-chars = 500, article-versions = 20").isLeft)
