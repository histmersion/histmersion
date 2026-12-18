package com.histmersion
package config.automation

import domain.automation.agents.Scratch

import hearth.kindlings.sconfigderivation.ConfigDecodingError
import munit.FunSuite
import org.ekrich.config.ConfigFactory

final class AgentStateConfigSuite extends FunSuite:
  private def read(digits: String, bytes: String): Either[ConfigDecodingError, Scratch.Limits] =
    AgentStateConfig.settings(
      ConfigFactory.parseString(
        s"histmersion { agents { enabled = false, state { number-digits = $digits, max-bytes = $bytes } } }"
      )
    )

  private def refusedUnder(key: String)(read: Either[ConfigDecodingError, Scratch.Limits]): Unit = read match
    case Left(refused) => assert(refused.getMessage.contains(key), refused.getMessage)
    case Right(read)   => fail(read.toString)

  test("histmersion.agents.state reads a number's most digits and a document's most bytes"):
    assertEquals(
      read(digits = "1000", bytes = "1048576"),
      Right(Scratch.Limits(Scratch.Digits(1000), Scratch.Bytes(1048576)))
    )

  test("a digit limit outside one to what PostgreSQL holds after the point is refused under its key"):
    Vector("0", "16384").foreach(digits =>
      refusedUnder("histmersion.agents.state.number-digits")(read(digits = digits, bytes = "1048576"))
    )

  test("a byte limit below one is refused under its key"):
    Vector("0", "-1").foreach(bytes =>
      refusedUnder("histmersion.agents.state.max-bytes")(read(digits = "1000", bytes = bytes))
    )
