package com.histmersion
package config.research

import domain.research.workflows.FilterInference

import munit.FunSuite
import org.ekrich.config.ConfigFactory

final class InferFilterConfigSuite extends FunSuite:
  test("infer-filter reads its four checks and bounds them as master did"):
    val root = ConfigFactory.parseString("""histmersion.agents.infer-filter {
      min-hits = 0
      max-hits = -4
      min-cited-share = 1.5
      sample = 5
      cited-shown = 40
      excerpt-chars = 4000
    }""")
    val read = InferFilterConfig.read(root).fold(problem => fail(problem.toString), identity)
    assertEquals(read.sample, FilterInference.Count(5))
    assertEquals(read.citedShown, FilterInference.Count(40))
    assertEquals(read.excerptChars, FilterInference.Count(4000))
    assertEquals(read.limits.minHits, FilterInference.Count(1))
    assertEquals(read.limits.maxHits, FilterInference.Count(1))
    assertEquals(read.limits.minCitedShare, FilterInference.Share(1.0))

  test("a missing or malformed infer-filter check is refused"):
    assert(InferFilterConfig.read(ConfigFactory.parseString("histmersion.agents.infer-filter.min-hits = 3")).isLeft)
    assert(
      InferFilterConfig
        .read(
          ConfigFactory.parseString(
            "histmersion.agents.infer-filter { min-hits = x, max-hits = 3, min-cited-share = 0.5, sample = 1 }"
          )
        )
        .isLeft
    )
