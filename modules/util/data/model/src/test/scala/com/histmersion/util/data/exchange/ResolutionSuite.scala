package com.histmersion
package util.data.exchange

import domain.kernel.entity.Id

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.util.UUID

final class ResolutionSuite extends FunSuite:
  private def answer(issue: PlanQuestions.Id, alternative: PlanQuestions.Alternative): PlanQuestions.Answer =
    PlanQuestions.Answer(issue, PlanQuestions.Choice(alternative, None), None)

  test("flags trim their boundary and preserve separators inside decision arguments"):
    assertEquals(
      Resolution.Flag.parsed(Resolution.Flag(" S-test = keep-right ")),
      Right(answer(PlanQuestions.Id("S-test"), PlanQuestions.Alternative.KeepRight))
    )
    assertEquals(
      Resolution.Flag.parsed(Resolution.Flag("O-test=file:a=b:part.md")),
      Right(
        PlanQuestions.Answer(
          PlanQuestions.Id("O-test"),
          PlanQuestions.Choice(PlanQuestions.Alternative.File, Some(PlanRelabels.Label("a=b:part.md"))),
          None
        )
      )
    )
    Vector(
      Resolution.Flag(""),
      Resolution.Flag("=keep-left"),
      Resolution.Flag(" =keep-left"),
      Resolution.Flag("S-test"),
      Resolution.Flag("S-test="),
      Resolution.Flag("S-test= "),
      Resolution.Flag("S-test=map"),
      Resolution.Flag("S-test=unknown")
    ).foreach(flag => assert(Resolution.Flag.parsed(flag).isLeft))

  test("later flags replace complete file answers and override policy and bundle independently"):
    val bundle = Id.of[Bundle](UUID(0L, 1L))
    val left = answer(PlanQuestions.Id("S-left"), PlanQuestions.Alternative.KeepLeft)
    val right = answer(PlanQuestions.Id("S-right"), PlanQuestions.Alternative.KeepRight)
    val file = Resolution(Vector(left, right), Some(PlanQuestions.Editions.Merge), Some(bundle))
    val changed = answer(left.issue, PlanQuestions.Alternative.KeepRight)
    val flags = Resolution(Vector(changed), Some(PlanQuestions.Editions.Separate), None)
    assertEquals(file.overriddenBy(flags), Resolution(Vector(right, changed), flags.editions, file.bundle))
    assertEquals(file.overriddenBy(Resolution.empty), file)
    assertEquals(Resolution.empty.overriddenBy(file), file)
    assertEquals(file.forBundle(bundle), Right(MergePlans.Resolutions(file.resolve, file.editions, file.bundle)))
    assert(file.forBundle(Id.of[Bundle](UUID(0L, 2L))).isLeft)
    assertEquals(Resolution.empty.forBundle(bundle), Right(MergePlans.Resolutions(Vector.empty, None)))

  test("streamed imports check resolution bundle identity before staging"):
    val bundle = Id.of[Bundle](UUID(0L, 1L))
    val selected = MergePlans.Resolutions(Vector.empty, None, Some(bundle))
    assertEquals(selected.checked(bundle), Right(()))
    assert(selected.checked(Id.of[Bundle](UUID(0L, 2L))).isLeft)
    assertEquals(selected.modify(_.bundle).setTo(None).checked(bundle), Right(()))

  private def emptyPlan: MergePlanner.Result = MergePlanner
    .decide(MergePlannerSuite.in(Vector.empty), Vector.empty, None)
    .fold(problems => fail(problems.toString), identity)

  test("empty templates retain bundle identity and the edition policy without invented decisions"):
    val plan = emptyPlan
    val template = Resolution.Text.template(plan, Resolution.empty).toString
    assert(template.contains(s"bundle: ${plan.manifest.bundleId.toString}\n"))
    assert(template.contains("resolve: {}\n"))
    assert(template.contains("  # editions: merge"))
    assert(!template.contains("texts:"))
    val separate = Resolution.empty.modify(_.editions).setTo(Some(PlanQuestions.Editions.Separate))
    assert(Resolution.Text.template(plan, separate).toString.contains("  editions: separate\n"))

  test("templates distinguish open, conditional, default, policy and chosen questions"):
    val keep = PlanQuestions.Choice(PlanQuestions.Alternative.KeepRight, None)
    val ids = Vector(
      PlanQuestions.Id("S-open"),
      PlanQuestions.Id("S-conditional"),
      PlanQuestions.Id("S-default"),
      PlanQuestions.Id("S-policy"),
      PlanQuestions.Id("S-chosen"),
      PlanQuestions.Id("S-info")
    )
    val issues = ids.zipWithIndex.map { (id, index) =>
      val question = MergePlannerSuite
        .question(id)
        .modify(_.suggested)
        .setTo(Some(keep))
        .modify(_.severity)
        .setTo(
          if index == 2 then PlanQuestions.Severity.Default
          else if index == 5 then PlanQuestions.Severity.Info
          else PlanQuestions.Severity.Blocking
        )
      val condition = Option.when(index == 1)(PlanQuestions.Condition(ids.head, PlanQuestions.Alternative.KeepRight))
      val decision = Option.when(index == 3)(PlanQuestions.Decision(keep, PlanQuestions.DecidedBy.Policy))
      PlanQuestions.Resolved(question, condition, decision)
    }
    val plan =
      emptyPlan
        .modify(_.issues)
        .setTo(PlanQuestions.Result(issues = issues, Vector.empty, Vector.empty, Vector.empty, declaration = issues))
    val current = Resolution(Vector(PlanQuestions.Answer(ids(4), keep, None)), Some(PlanQuestions.Editions.Merge), None)
    val template = Resolution.Text.template(plan, current).toString
    assert(template.contains("  S-open:    #"))
    assert(template.contains("  # S-conditional: keep-right    # if S-open = keep-right:"))
    assert(template.contains("  # S-default: keep-right    # default"))
    assert(template.contains("  # S-policy: keep-right    # by policy"))
    assert(template.contains("  S-chosen: keep-right    #"))
    assert(!template.contains("S-info:"))

  test("replacement text templates preserve trailing newlines and sort text blocks by issue"):
    val endings = Vector(Diff3.Text("body"), Diff3.Text("body\n"), Diff3.Text("body\n\n"))
    val ids = Vector(PlanQuestions.Id("O-z"), PlanQuestions.Id("O-a"), PlanQuestions.Id("O-m"))
    val current = Resolution(
      ids.zip(endings).map { (id, text) =>
        PlanQuestions.Answer(
          id,
          PlanQuestions.Choice(PlanQuestions.Alternative.File, Some(PlanRelabels.Label("body.md"))),
          Some(text)
        )
      },
      None,
      None
    )
    val template = Resolution.Text.template(emptyPlan, current).toString
    assert(template.endsWith("texts:\n  O-a: |2\n    body\n  O-m: |2+\n    body\n\n  O-z: |2-\n    body\n"))
