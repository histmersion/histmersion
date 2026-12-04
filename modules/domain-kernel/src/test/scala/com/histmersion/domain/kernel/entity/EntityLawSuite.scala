package com.histmersion.domain.kernel.entity

import java.time.Instant
import munit.FunSuite
import org.scalacheck.{Arbitrary, Gen, Prop, Test}

final class EntityLawSuite extends FunSuite:
  final private class Source
  final private class Run

  private def holds(property: Prop): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(1_000), property)
    assert(result.passed, result.status.toString)

  private val moments: Gen[Instant] = Gen.choose(0L, 140_000_000_000_000L).map(Instant.ofEpochMilli)
  private val randoms: Gen[Id.Random] =
    for
      high <- Arbitrary.arbitrary[Long]
      low <- Arbitrary.arbitrary[Long]
    yield Id.Random(high = high, low = low)

  test("a v7 id is a version 7, RFC variant UUID that keeps its millisecond"):
    holds(Prop.forAll(moments, randoms) { (at, random) =>
      val id = Id.v7[Source](at, random)
      id.isVersion7 && id.createdAt.equals(at)
    })

  test("ids made at a later millisecond order after earlier ones"):
    holds(Prop.forAll(moments, moments, randoms, randoms) { (a, b, first, second) =>
      val earlier = Id.v7[Source](at = if a.isBefore(b) then a else b, random = first)
      val later = Id.v7[Source](at = if a.isBefore(b) then b else a, random = second)
      a.equals(b) || Ordering[Id[Source]].lt(earlier, later)
    })

  test("ids of different entities do not compare"):
    val errors = compileErrors(
      "Id.v7[Source](Instant.EPOCH, Id.Random(high = 1L, low = 2L)) == Id.v7[Run](Instant.EPOCH, Id.Random(high = 1L, low = 2L))"
    )
    assert(errors.contains("cannot be compared"), errors)

  test("revisions count up from the first"):
    val first = Revision.first[Source]
    assert(first.next.isAfter(first))
    assert(!first.isAfter(first.next))
    assert(first.next.next == first.next.next)
    assert(Revision.first[Run].next.isAfter(Revision.first[Run]))

  test("revisions of different entities do not compare"):
    val errors = compileErrors("Revision.first[Source] == Revision.first[Run]")
    assert(errors.contains("cannot be compared"), errors)
