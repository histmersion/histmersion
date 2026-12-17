package com.histmersion
package config.data

import util.data.checks.LintReport

import munit.FunSuite
import org.ekrich.config.ConfigFactory

final class LintConfigSuite extends FunSuite:
  test("lint.max-items becomes the report's item limit"):
    val config = ConfigFactory.parseString("histmersion.lint { max-items = 50, suggestions = 3 }")
    assertEquals(LintConfig.read(config), Right(LintReport.Limit(50)))

  test("a missing or non-numeric max-items is refused"):
    assert(LintConfig.read(ConfigFactory.parseString("histmersion.lint { suggestions = 3 }")).isLeft)
    assert(LintConfig.read(ConfigFactory.parseString("histmersion.lint.max-items = many")).isLeft)
