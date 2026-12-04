package com.histmersion.api.kernel.time

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import com.histmersion.kernel.boundary.json.NewtypeJson.given
import munit.FunSuite
import org.scalacheck.{Arbitrary, Prop, Test}
import sttp.tapir.Schema

final class YearWireLawSuite extends FunSuite:
  private def holds(property: Prop): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(500), property)
    assert(result.passed, result.status.toString)

  test("the client's Year carries every number, BCE and year 0 included: the server alone judges it"):
    holds(Prop.forAll(Arbitrary.arbitrary[Long]) { raw =>
      val json = writeToString(raw)
      writeToString(readFromString[Year](json)) == json
    })
    assertEquals(writeToString(Year(0L)), "0")
    assertEquals(writeToString(Year(-3300L)), "-3300")

  test("the client's Year has its base type's schema"):
    assertEquals[Any, Any](summon[Schema[Year]].schemaType, Schema.schemaForLong.schemaType)
