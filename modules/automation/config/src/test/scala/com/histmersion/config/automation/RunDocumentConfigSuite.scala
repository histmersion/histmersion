package com.histmersion
package config.automation

import domain.automation.agents.RunService

import munit.FunSuite
import org.ekrich.config.{Config, ConfigFactory}

final class RunDocumentConfigSuite extends FunSuite:
  private def configured: Config = ConfigFactory.parseString("""histmersion.agents.run-documents {
    integer-digits = 4
    fractional-digits = 2
    max-bytes = 100
  }""")

  test("document bounds decode into the durable owner's settings"):
    val settings = RunDocumentConfig.settings(configured).fold(error => fail(error.toString), identity)
    assertEquals(
      settings,
      RunService.DocumentLimits(
        RunService.IntegerDigits(4),
        RunService.FractionalDigits(2),
        RunService.DocumentBytes(100)
      )
    )

  test("invalid document limits are refused eagerly"):
    Vector("integer-digits" -> "0", "fractional-digits" -> "-1", "max-bytes" -> "0", "max-bytes" -> "2147483648")
      .foreach { (key, value) =>
        assert(
          RunDocumentConfig
            .settings(
              ConfigFactory.parseString(s"histmersion.agents.run-documents.$key = $value").withFallback(configured)
            )
            .isLeft
        )
      }
