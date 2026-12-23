package com.histmersion
package config.research

import domain.automation.models.{ModelStep, ToolLoop}
import domain.research.articles.review.Ledger
import domain.research.workflows.{ReviewArticle, ReviewPanel}

import munit.FunSuite
import org.ekrich.config.ConfigFactory

import java.time.Duration

final class ReviewArticleConfigSuite extends FunSuite:
  private val steps =
    ModelStep.Limits(
      ToolLoop.Iteration(3),
      ToolLoop.MaxTokens(1024),
      ModelStep.Retries(2),
      ModelStep.Chars(60000),
      ModelStep.Retry(ModelStep.Chars(60000), ModelStep.Points(20))
    )

  private def review(finalPanel: String): String =
    s"""histmersion {
      agents.review {
        max-rounds = 3, rounds-cap = 5, article-chars = 60000, fixer-max-tokens = 16000
        fixer-turns-per-finding = 1, fixer-turns-cap = 40, recheck-turns = 6, spot-checks = 3
        ledger-closed-lines = 60, final-panel = $finalPanel, critique-pairs = 40, critique-reasoned = 40
        backlog-chars = 1500
      }
      agents.verify.quote-min-ratio = 0.9
      limits.coverage-reason-chars = 500
    }"""

  test("review-article reads its settings, the quote ratio and the reason length"):
    val read = ReviewArticleConfig
      .read(ConfigFactory.parseString(review("always")), steps, Duration.ofSeconds(30))
      .fold(problem => fail(problem.toString), identity)
    assertEquals(read.maxRounds, ReviewPanel.Count(3))
    assertEquals(read.finalPanel, ReviewArticle.FinalPanel.Always)
    assertEquals(read.minRatio, ReviewPanel.MinRatio(0.9))
    assertEquals(read.reasonChars, ReviewPanel.Count(500))
    assertEquals(read.backlogChars, Ledger.Backlog.Chars(1500))

  test("an unknown final panel reads as clear, and a missing key is refused"):
    val read = ReviewArticleConfig
      .read(ConfigFactory.parseString(review("sometimes")), steps, Duration.ofSeconds(30))
      .fold(problem => fail(problem.toString), identity)
    assertEquals(read.finalPanel, ReviewArticle.FinalPanel.Clear)
    assert(
      ReviewArticleConfig
        .read(ConfigFactory.parseString("histmersion.agents.review.max-rounds = 3"), steps, Duration.ofSeconds(30))
        .isLeft
    )
