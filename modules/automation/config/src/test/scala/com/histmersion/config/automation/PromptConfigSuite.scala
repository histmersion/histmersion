package com.histmersion
package config.automation

import domain.automation.agents.generation.Canonical

import munit.FunSuite
import org.ekrich.config.ConfigFactory

final class PromptConfigSuite extends FunSuite:
  test("the existing prompt directory setting remains live data with trimmed optional placement"):
    val selected = PromptConfig
      .directory(
        ConfigFactory.parseString("histmersion.agents.prompts-dir = \"  custom/prompts  \"")
      )
      .fold(error => fail(error.getMessage), identity)
    assertEquals(Canonical.Directory.specified(selected), Some(Canonical.Directory("custom/prompts")))
    assertEquals(Canonical.Directory.specified(Canonical.Directory(" \t")), None)

  test("a missing or non-text prompt directory is refused"):
    assert(PromptConfig.directory(ConfigFactory.parseString("")).isLeft)
    assert(PromptConfig.directory(ConfigFactory.parseString("histmersion.agents.prompts-dir = []")).isLeft)
