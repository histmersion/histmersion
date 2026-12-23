package com.histmersion
package config.library

import domain.automation.models.{ModelStep, ToolLoop}
import domain.library.acquisition.Scholarly
import domain.library.workflows.AcquisitionSweep

import munit.FunSuite
import org.ekrich.config.ConfigFactory

import java.time.Duration

final class AcquisitionWorkflowConfigSuite extends FunSuite:
  private val steps =
    ModelStep.Limits(
      ToolLoop.Iteration(4),
      ToolLoop.MaxTokens(3000),
      ModelStep.Retries(2),
      ModelStep.Chars(10000),
      retry = ModelStep.Retry(ModelStep.Chars(60000), ModelStep.Points(20))
    )
  private val limit = Duration.ofSeconds(60)

  test("the existing scheduler keys supply discovery and ranking bounds"):
    val read = AcquisitionWorkflowConfig
      .settings(
        ConfigFactory.parseString("""histmersion.agents.scheduler {
      discover-per-query = 15
      sweep-candidates = 30
      enabled = false
    }"""),
        steps,
        limit
      )
      .fold(error => fail(error.toString), identity)
    assertEquals(read.perQuery, Scholarly.Limit(15))
    assertEquals(
      read.bounds,
      AcquisitionSweep.Bounds(
        candidates = AcquisitionSweep.Limit(30),
        authors = AcquisitionSweep.Limit(4),
        abstractChars = AcquisitionSweep.Limit(600)
      )
    )
    assertEquals(read.steps, steps)
    assertEquals(read.limit, limit)

  test("nonpositive or missing discovery and candidate limits are refused"):
    Vector(
      "histmersion.agents.scheduler { discover-per-query = 0, sweep-candidates = 30 }",
      "histmersion.agents.scheduler { discover-per-query = 15, sweep-candidates = 0 }",
      "histmersion.agents.scheduler { discover-per-query = 15 }"
    ).foreach(source =>
      assert(AcquisitionWorkflowConfig.settings(ConfigFactory.parseString(source), steps, limit).isLeft)
    )
