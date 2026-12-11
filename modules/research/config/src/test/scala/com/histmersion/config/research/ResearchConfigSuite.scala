package com.histmersion
package config.research

import domain.library.search.Search

import munit.FunSuite
import org.ekrich.config.ConfigFactory

final class ResearchConfigSuite extends FunSuite:
  test("histmersion.limits.coverage-sources reads as the most of a filter's sources one coverage checks"):
    assertEquals(
      ResearchConfig
        .settings(ConfigFactory.parseString("histmersion { limits { coverage-sources = 1000, search = 20 } }"))
        .map(_.coverageSources),
      Right(Search.Selection.Most(1000))
    )

  test("a coverage that checks no source at all is a setting; a negative one is refused"):
    assertEquals(
      ResearchConfig
        .settings(ConfigFactory.parseString("histmersion { limits { coverage-sources = 0 } }"))
        .map(_.coverageSources),
      Right(Search.Selection.Most(0))
    )
    assert(
      ResearchConfig.settings(ConfigFactory.parseString("histmersion { limits { coverage-sources = -1 } }")).isLeft
    )
