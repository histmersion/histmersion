package com.histmersion
package api.automation.agents

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import munit.FunSuite

final class RunStatusQuerySuite extends FunSuite:
  test("one run is asked for by its id alone, with no compare list"):
    val asked = readFromString[RunInfo.StatusQuery]("""{"id":"00000000-0000-0000-0000-000000000007"}""")
    assertEquals(asked.compare, None)
    assert(asked.id.nonEmpty)

  test("a status query reads back what it writes, with and without runs to compare"):
    val one = readFromString[RunInfo.StatusQuery]("""{"id":"00000000-0000-0000-0000-000000000007"}""")
    val compared = readFromString[RunInfo.StatusQuery](
      """{"compare":["00000000-0000-0000-0000-000000000007","00000000-0000-0000-0000-000000000008"]}"""
    )
    Vector(one, compared).foreach(query =>
      assertEquals(readFromString[RunInfo.StatusQuery](writeToString(query)), query)
    )
    assertEquals(compared.compare.map(_.size), Some(2))
