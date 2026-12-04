package com.histmersion.kernel.boundary.text

import com.histmersion.kernel.boundary.text.Exhibits.{Caption, Folio}
import com.histmersion.kernel.boundary.text.Show.shown
import munit.FunSuite
import org.scalacheck.{Arbitrary, Prop, Test}

final class ShowLawSuite extends FunSuite:
  private def holds(property: Prop): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(500), property)
    assert(result.passed, result.status.toString)

  test("a Pure newtype shows as its base value"):
    holds(Prop.forAll(Arbitrary.arbitrary[String]) { raw =>
      Caption.parse(raw).toOption.forall(_.shown == raw)
    })

  test("a constrained newtype shows as the base value it was parsed from"):
    holds(Prop.forAll(Arbitrary.arbitrary[Long]) { raw =>
      Folio.parse(raw).toOption.forall(_.shown == raw.toString)
    })

  test("a literal newtype shows as its literal"):
    assertEquals(Caption("Lion Gate").shown, "Lion Gate")
    assertEquals(Folio(12L).shown, "12")
