package com.histmersion
package config.automation

import domain.automation.agents.RunToken

import hearth.kindlings.sconfigderivation.ConfigDecodingError
import munit.FunSuite
import org.ekrich.config.ConfigFactory

import java.time.Duration

final class RunTokenConfigSuite extends FunSuite:
  private def read(seconds: String): Either[ConfigDecodingError, RunToken.Grace] =
    RunTokenConfig.settings(
      ConfigFactory.parseString(s"histmersion { agents { run-tokens { grace-seconds = $seconds } } }")
    )

  test("histmersion.agents.run-tokens.grace-seconds lengthens a step's limit into its token's lifetime"):
    assertEquals(
      read("60").map(_.after(Duration.ofMinutes(5))),
      Right(RunToken.Lifetime.of(Duration.ofSeconds(360)))
    )

  test("a grace outside one second to an hour is refused under its key"):
    Vector("0", "3601").foreach(seconds =>
      read(seconds) match
        case Left(refused) => assert(refused.getMessage.contains("histmersion.agents.run-tokens.grace-seconds"))
        case Right(grace)  => fail(grace.toString)
    )
