package com.histmersion
package util.data.exchange

import domain.kernel.problem.Problems
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

final class PlanRunsSuite extends FunSuite:
  import MergePlannerSuite.*

  private def context: PairQuestions =
    PairQuestions(in(Vector.empty), Vector.empty, Map.empty, Vector.empty, Vector.empty)

  test("every owner contributes questions in registry order at each stage"):
    val first = question(PlanQuestions.Id("S-first"))
    val second = question(PlanQuestions.Id("S-second"))
    val runs = PlanRuns(
      Vector(
        new Run(sources = Vector(first), owned = Vector(second)),
        new Run(sources = Vector(second), rows = Vector(first))
      )
    )
    assertEquals(runs.sourceQuestions(context), Vector(first, second))
    assertEquals(runs.ownedQuestions(context), Vector(second))
    assertEquals(runs.rowQuestions(context), Vector(first))

  test("argument validation uses the first owner that recognizes the question"):
    val first: Problems = NonEmptyVector.one(PlanQuestions.Refused.Stale(PlanQuestions.Id("S-first")))
    val second: Problems = NonEmptyVector.one(PlanQuestions.Refused.Stale(PlanQuestions.Id("S-second")))
    val runs = PlanRuns(Vector(new Run(), new Run(validation = Some(first)), new Run(validation = Some(second))))
    assertEquals(
      runs.checked(question(PlanQuestions.Id("S-asked")), PlanQuestions.Choice(PlanQuestions.Alternative.Map, None)),
      Some(Left(first))
    )
    assertEquals(
      PlanRuns(Vector.empty)
        .checked(question(PlanQuestions.Id("S-asked")), PlanQuestions.Choice(PlanQuestions.Alternative.Map, None)),
      None
    )

  test("every owner contributes merge effects and later replacements retain ownership order"):
    val one = line(uid(1), PlanRelabels.Label("one"), BundlePlan.Rev("one"))
    val two = one.modify(_.label).setTo(PlanRelabels.Label("two"))
    val first = PlanMerge.empty
      .modify(_.replacements)
      .setTo(Vector(one))
      .modify(_.information)
      .setTo(Vector(PlanQuestions.Text("first")))
    val second = PlanMerge.empty
      .modify(_.replacements)
      .setTo(Vector(two))
      .modify(_.information)
      .setTo(Vector(PlanQuestions.Text("second")))
    val result =
      PlanRuns(Vector(new Run(foreign = Vector(one), merge = first), new Run(foreign = Vector(one), merge = second)))
        .merged(context, PlanQuestions(Vector.empty).resolved(Vector.empty, Map.empty, None))
        .fold(problems => fail(problems.toString), identity)
    assertEquals(result.merge.replacements, Vector(two))
    assertEquals(result.merge.information, Vector(PlanQuestions.Text("first"), PlanQuestions.Text("second")))
    assertEquals(result.next.foreign, Vector(one, two))

  test("localization reaches every owner without changing contribution order"):
    val one = line(uid(1), PlanRelabels.Label("one"), BundlePlan.Rev("one"))
    val two = line(uid(2), PlanRelabels.Label("two"), BundlePlan.Rev("two"))
    val result = PlanRuns(Vector(new Run(foreign = Vector(one)), new Run(foreign = Vector(two))))
      .localized(Map(uid(1) -> uid(3), uid(2) -> uid(4)), Map(uid(3) -> PlanRelabels.Label("new-one")))
      .fold(problems => fail(problems.toString), identity)
    assertEquals(result.foreign.map(_.uid), Vector(uid(3), uid(4)))
    assertEquals(result.foreign.map(_.label), Vector(PlanRelabels.Label("new-one"), PlanRelabels.Label("two")))
