package com.histmersion
package config.automation

import domain.automation.agents.ToolResultCap

import hearth.kindlings.sconfigderivation.ConfigDecodingError
import munit.FunSuite
import org.ekrich.config.ConfigFactory

final class ToolResultCapConfigSuite extends FunSuite:
  private def read(result: String, body: String, rows: String): Either[ConfigDecodingError, ToolResultCap] =
    ToolResultCapConfig.settings(
      ConfigFactory.parseString(
        s"histmersion { agents { tools { result-max-chars = $result, body-chars = $body, query-max-rows = $rows } } }"
      )
    )

  test("histmersion.agents.tools reads the result cap, the body slice and the query's rows"):
    assertEquals(
      read(result = "8000", body = "4000", rows = "50"),
      Right(ToolResultCap(ToolResultCap.Chars(8000), ToolResultCap.Chars(4000), ToolResultCap.Rows(50)))
    )

  test("zero turns a cap off, and a negative one is refused under its key"):
    assertEquals(
      read(result = "0", body = "0", rows = "0"),
      Right(ToolResultCap(ToolResultCap.Chars(0), ToolResultCap.Chars(0), ToolResultCap.Rows(0)))
    )
    read(result = "-1", body = "4000", rows = "50") match
      case Left(refused) => assert(refused.getMessage.contains("histmersion.agents.tools.result-max-chars"))
      case Right(read)   => fail(read.toString)
