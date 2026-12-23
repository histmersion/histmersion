package com.histmersion
package config.research

import domain.automation.models.{ModelStep, ToolLoop}
import domain.research.workflows.ArticlePlanning

import munit.FunSuite
import org.ekrich.config.ConfigFactory

import java.time.Duration

final class ProposeArticlesConfigSuite extends FunSuite:
  private val steps =
    ModelStep.Limits(
      ToolLoop.Iteration(3),
      ToolLoop.MaxTokens(1024),
      ModelStep.Retries(2),
      ModelStep.Chars(60000),
      ModelStep.Retry(ModelStep.Chars(60000), ModelStep.Points(20))
    )

  test("propose-articles reads agents.seed, with the vocabulary and overlap sizes master kept as constants"):
    val read = ProposeArticlesConfig
      .read(
        ConfigFactory.parseString(
          "histmersion.agents.seed { max-articles = 6, min-sources = 5, max-overlap = 0.5, vocabulary = 40, overlap-sources = 1000 }"
        ),
        steps,
        Duration.ofSeconds(30)
      )
      .fold(problem => fail(problem.toString), identity)
    assertEquals(read.maxArticles, ArticlePlanning.Count(6))
    assertEquals(read.minSources, ArticlePlanning.Count(5))
    assertEquals(read.maxOverlap, ArticlePlanning.Share(0.5))
    assertEquals(read.vocabulary, ArticlePlanning.Count(40))
    assertEquals(read.overlapSources, ArticlePlanning.Count(1000))

  test("a missing key is refused"):
    assert(
      ProposeArticlesConfig
        .read(ConfigFactory.parseString("histmersion.agents.seed.max-articles = 6"), steps, Duration.ofSeconds(30))
        .isLeft
    )
