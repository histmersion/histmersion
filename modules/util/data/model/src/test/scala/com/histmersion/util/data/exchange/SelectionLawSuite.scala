package com.histmersion
package util.data.exchange

import domain.kernel.entity.Id
import util.identity.Record

import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

import java.util.UUID

final class SelectionLawSuite extends FunSuite:
  private def check(law: Prop): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(1000), law)
    assert(result.passed, result.toString)

  private val labels: Vector[PlanRelabels.Label] = Vector(
    PlanRelabels.Label("a"),
    PlanRelabels.Label("A"),
    PlanRelabels.Label("é"),
    PlanRelabels.Label("!"),
    PlanRelabels.Label("𐎀"),
    PlanRelabels.Label("\ue000"),
    PlanRelabels.Label("a-2"),
    PlanRelabels.Label("a-3")
  )
  private val ids: Vector[Id[Record]] = Vector.tabulate(8)(index => Id.of[Record](new UUID(0L, index.toLong)))

  test("rename decisions exactly enforce injectivity, single sources and freedom from occupied names"):
    val pair = for
      from <- Gen.oneOf(labels)
      to <- Gen.oneOf(labels)
    yield PlanRelabels.Rename(from = from, to = to)
    check(Prop.forAll(Gen.containerOf[Set, PlanRelabels.Label](Gen.oneOf(labels)), Gen.listOf(pair)) {
      (taken, proposed) =>
        val distinct = proposed.distinct
        val valid = distinct.map(_.from).distinct.size == distinct.size &&
          distinct.map(_.to).distinct.size == distinct.size && distinct.forall(rename => !taken(rename.to))
        val first = PlanRelabels.of(taken, proposed.toVector)
        val second = PlanRelabels.of(taken, proposed.reverse.toVector)
        first.isRight == valid && second.isRight == valid &&
        first.toOption.map(_.renames) == second.toOption.map(_.renames)
    })

  test("rename output uses a total Unicode code-point order independent of insertion order"):
    val proposed =
      labels.zipWithIndex.map((from, index) => PlanRelabels.Rename(from = from, to = labels((index + 1) % labels.size)))
    val result = PlanRelabels.of(Set.empty, proposed).fold(problems => fail(problems.toString), identity)
    assertEquals(
      result.renames.map(_.from),
      Vector(labels(3), labels(1), labels(0), labels(6), labels(7), labels(2), labels(5), labels(4))
    )

  test("fold decisions refuse cycles, chains, self-folds and multiple targets and allow many-to-one folds"):
    val pair = for
      from <- Gen.oneOf(ids)
      to <- Gen.oneOf(ids)
    yield PlanFolds.Fold(from = from, to = to)
    check(Prop.forAll(Gen.listOf(pair)) { proposed =>
      val distinct = proposed.distinct
      val sources = distinct.map(_.from).toSet
      val valid = sources.size == distinct.size && distinct.forall(fold => !sources(fold.to))
      val first = PlanFolds.of(proposed.toVector)
      val second = PlanFolds.of(proposed.reverse.toVector)
      first.isRight == valid && second.isRight == valid &&
      first.toOption.map(_.folds) == second.toOption.map(_.folds) &&
      first.toOption.forall(folds => ids.forall(uid => folds.target(folds.target(uid)) == folds.target(uid)))
    })
    assert(
      PlanFolds
        .of(Vector(PlanFolds.Fold(from = ids(0), to = ids(2)), PlanFolds.Fold(from = ids(1), to = ids(2))))
        .isRight
    )

  test("a fold target outside the decision remains unchanged"):
    val result = PlanFolds
      .of(Vector(PlanFolds.Fold(from = ids(0), to = ids(1))))
      .fold(problems => fail(problems.toString), identity)
    assertEquals(result.target(ids(0)), ids(1))
    assertEquals(result.target(ids(7)), ids(7))
