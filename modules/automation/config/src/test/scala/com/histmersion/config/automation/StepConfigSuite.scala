package com.histmersion
package config.automation

import domain.automation.models.{ModelStep, ToolLoop}

import munit.FunSuite
import org.ekrich.config.ConfigFactory

final class StepConfigSuite extends FunSuite:
  test("a step's iterations, output tokens, retries and the probe's answer excerpt read from agents.step"):
    val limits = StepConfig
      .limits(
        ConfigFactory.parseString(
          "histmersion.agents.step { max-iterations = 6, max-tokens = 4096, max-retries = 2, probe-answer-chars = 2000 }"
        )
      )
      .fold(error => fail(error.getMessage), identity)
    assertEquals(
      limits,
      ModelStep.Limits(ToolLoop.Iteration(6), ToolLoop.MaxTokens(4096), ModelStep.Retries(2), ModelStep.Chars(2000))
    )
    assertEquals(
      (limits.probe.maxIterations, limits.probe.maxTokens),
      (ToolLoop.Iteration(3), ToolLoop.MaxTokens(512)),
      "the probe takes at most 3 iterations and 512 output tokens, as master's did"
    )
