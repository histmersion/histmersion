package com.histmersion
package kernel.boundary.dom

import munit.FunSuite
import org.scalacheck.{Arbitrary, Prop, Test}

import java.util.UUID

final class UuidTextLawSuite extends FunSuite:
  test("UUID DOM text round-trips both halves without loss"):
    val codec = summon[DomText[UUID]]
    val property = Prop.forAll(Arbitrary.arbitrary[Long], Arbitrary.arbitrary[Long]) { (one, other) =>
      val value = UUID(one, other)
      codec.read(codec.write(value)).contains(value)
    }
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(300), property)
    assert(result.passed, result.status.toString)

  test("malformed UUIDs are refused at the DOM boundary"):
    assert(summon[DomText[UUID]].read("not-a-uuid").isLeft)
