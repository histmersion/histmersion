package com.histmersion
package kernel.boundary.dom

import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

import java.util.UUID

final class DomTextLawSuite extends FunSuite:
  private def holds(property: Prop): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(300), property)
    assert(result.passed, result.status.toString)

  test("UUIDs round-trip over every bit"):
    holds(Prop.forAll(Gen.long, Gen.long) { (most, least) =>
      val value = new UUID(most, least)
      val boundary = summon[DomText[UUID]]
      boundary.read(boundary.write(value)).exists(_.equals(value))
    })

  test("malformed UUIDs are refused"):
    assert(summon[DomText[UUID]].read("no-id").isLeft)
