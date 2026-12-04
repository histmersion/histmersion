package com.histmersion.util.nonempty

import munit.FunSuite
import org.scalacheck.{Arbitrary, Gen, Prop, Test}

final class NonEmptyVectorLawSuite extends FunSuite:
  private val elements: Gen[Vector[Int]] = Gen.containerOf[Vector, Int](Arbitrary.arbitrary[Int])
  private val nonEmpty: Gen[NonEmptyVector[Int]] =
    for
      head <- Arbitrary.arbitrary[Int]
      tail <- elements
    yield NonEmptyVector.prepend(head = head, tail = tail)

  private def holds(property: Prop): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(500), property)
    assert(result.passed, result.status.toString)

  test("from answers a vector exactly when the sequence has an element, keeping every element in order"):
    holds(Prop.forAll(elements) { vector =>
      NonEmptyVector.from(vector).map(_.toVector) == Option.when(vector.nonEmpty)(vector)
    })

  test("head, tail and last are the first, the rest and the final element"):
    holds(Prop.forAll(nonEmpty) { values =>
      values.head == values.toVector.head && values.tail == values.toVector.tail &&
      values.last == values.toVector.last && values.length >= 1
    })

  test("map, concat, appended and prepended agree with Vector's"):
    holds(Prop.forAll(nonEmpty, nonEmpty) { (a, b) =>
      a.map(_ + 1).toVector == a.toVector.map(_ + 1) &&
      a.concat(b).toVector == a.toVector ++ b.toVector &&
      a.appended(7).toVector == a.toVector :+ 7 &&
      a.prepended(7).toVector == 7 +: a.toVector
    })

  test("flatMap, distinct, sorted and filter agree with Vector's"):
    holds(Prop.forAll(nonEmpty) { values =>
      values.flatMap(v => NonEmptyVector.of(v, v)).toVector == values.toVector.flatMap(v => Vector(v, v)) &&
      values.distinct.toVector == values.toVector.distinct &&
      values.sorted.toVector == values.toVector.sorted &&
      values.filter(_ > 0).map(_.toVector) == NonEmptyVector.from(values.toVector.filter(_ > 0)).map(_.toVector)
    })

  test("equality and hashing follow the elements"):
    holds(Prop.forAll(nonEmpty) { values =>
      val copy = NonEmptyVector.prepend(head = values.head, tail = values.tail)
      copy == values && copy.hashCode == values.hashCode
    })

  test("an empty sequence has no non-empty vector"):
    assertEquals(NonEmptyVector.from(Vector.empty[Int]), None)
