package com.histmersion
package config.research

import domain.automation.models.{ModelStep, ToolLoop}
import domain.research.workflows.{CompileArticle, CompileEvidence, ReviewPanel}

import munit.FunSuite
import org.ekrich.config.ConfigFactory

import java.time.Duration

final class CompileArticleConfigSuite extends FunSuite:
  private val steps =
    ModelStep.Limits(
      ToolLoop.Iteration(3),
      ToolLoop.MaxTokens(1024),
      ModelStep.Retries(2),
      ModelStep.Chars(60000),
      ModelStep.Retry(ModelStep.Chars(60000), ModelStep.Points(20))
    )

  private def compile(review: String): String =
    s"""histmersion {
      agents.compile {
        max-sources = 20, record-chars = 12000, max-claims = 12, draft-max-tokens = 16000, review = $review
      }
      agents.verify.quote-min-ratio = 0.9
      limits.coverage-reason-chars = 500
    }"""

  test("compile-article reads its settings, the quote ratio and the reason length"):
    val read = CompileArticleConfig
      .read(ConfigFactory.parseString(compile("true")), steps, Duration.ofSeconds(30))
      .fold(problem => fail(problem.toString), identity)
    assertEquals(read.maxSources, CompileEvidence.Count(20))
    assertEquals(read.recordChars, CompileEvidence.Count(12000))
    assertEquals(read.maxClaims, CompileEvidence.Count(12))
    assertEquals(read.draftMaxTokens, ToolLoop.MaxTokens(16000))
    assertEquals(read.review, CompileArticle.Review.Chained)
    assertEquals(read.minRatio, ReviewPanel.MinRatio(0.9))
    assertEquals(read.reasonChars, ReviewPanel.Count(500))

  test("review = false leaves the review unchained, and a missing key is refused"):
    val read = CompileArticleConfig
      .read(ConfigFactory.parseString(compile("false")), steps, Duration.ofSeconds(30))
      .fold(problem => fail(problem.toString), identity)
    assertEquals(read.review, CompileArticle.Review.Unchained)
    assert(
      CompileArticleConfig
        .read(ConfigFactory.parseString("histmersion.agents.compile.max-sources = 3"), steps, Duration.ofSeconds(30))
        .isLeft
    )
