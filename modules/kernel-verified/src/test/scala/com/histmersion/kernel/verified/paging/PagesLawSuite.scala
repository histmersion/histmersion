package com.histmersion
package kernel.verified.paging

import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

final class PagesLawSuite extends FunSuite:
  private def totals: Gen[BigInt] =
    Gen
      .oneOf(Gen.choose(-3L, 5_000L), Gen.choose(0L, Long.MaxValue), Gen.oneOf(0L, 1L, 999L, 1_000L, 1_001L))
      .map(BigInt(_))

  private def sizes: Gen[BigInt] = Gen.oneOf(Gen.choose(-1L, 1_000L), Gen.oneOf(1L, 7L, 1_000L)).map(BigInt(_))

  private def holds(property: Prop): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(2_000), property)
    assert(result.passed, result.status.toString)

  test("the page count covers every row, its last page holds one at least, and no rows means no pages"):
    holds(Prop.forAll(totals, sizes) { (total, size) =>
      val count = Pages.count(total = total, size = size)
      count >= 0 && (
        !(total >= 0 && size >= 1) ||
          (count * size >= total && (count == 0 || (count - 1) * size < total) && (count == 0) == (total == 0))
      )
    })

  test("the last page starts on a page boundary and is never empty"):
    holds(Prop.forAll(totals, sizes) { (total, size) =>
      val last = Pages.last(total = total, size = size)
      if total >= 1 && size >= 1 then last % size == 0 && last < total && total <= last + size else last == 0
    })

  test("a next page follows only while rows remain after this one"):
    holds(Prop.forAll(totals, sizes, totals) { (from, size, total) =>
      Pages.follows(
        from = from,
        size = size,
        total = total
      ) == (from >= 0 && size >= 1 && total >= 0 && from + size < total)
    })

  test("examples: 0, 1,000 and 1,001 rows in pages of 1,000"):
    val size = BigInt(1_000)
    assertEquals(Pages.count(total = BigInt(1_001), size = size), BigInt(2))
    assertEquals(Pages.last(total = BigInt(1_001), size = size), BigInt(1_000))
    assertEquals(Pages.last(total = BigInt(1_000), size = size), BigInt(0))
    assertEquals(Pages.last(total = BigInt(0), size = size), BigInt(0))
    assert(!Pages.follows(from = BigInt(0), size = size, total = BigInt(1_000)))
