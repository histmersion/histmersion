package com.histmersion
package util.data.exchange

import domain.kernel.entity.Id as EntityId
import util.identity.Record

import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

import java.util.UUID

final class PlanQuestionsSuite extends FunSuite:
  import PlanQuestions.{Alternative as Alt, Choice, Condition, DecidedBy, Id, Issue, Severity}

  private def choice(kind: Alt): Choice = Choice(
    kind,
    kind match
      case Alt.Map | Alt.RenameLeft | Alt.RenameRight | Alt.File => Some(PlanRelabels.Label("target"))
      case Alt.Both | Alt.KeepLeft | Alt.KeepRight | Alt.Concat | Alt.Hull | Alt.Merge | Alt.KeepUnanchored |
          Alt.Drop =>
        None
  )
  private def issue(
      id: Id,
      kind: PlanQuestions.Kind,
      options: Vector[Alt],
      condition: Option[Condition] = None,
      severity: Severity = Severity.Blocking,
      suggested: Option[Choice] = None
  ): Issue = Issue(
    id = id,
    kind = kind,
    entity = Kind.Source,
    severity = severity,
    title = PlanQuestions.Text("question"),
    left = None,
    right = None,
    rationale = Vector.empty,
    options = options,
    suggested = suggested,
    condition = condition,
    detail = None,
    importable = Set.empty
  )
  private def gate: Issue = issue(Id("S-gate"), PlanQuestions.Kind.SameWork, Vector(Alt.Map, Alt.Both))

  test("remembered answers keep declaration order independently of display and supplied order") {
    val first = issue(Id("S-z"), PlanQuestions.Kind.NotesDiffers, Vector(Alt.KeepLeft, Alt.KeepRight))
    val second = issue(Id("S-a"), PlanQuestions.Kind.SummaryDiffers, Vector(Alt.KeepLeft, Alt.KeepRight))
    val answers = Vector(second, first).map(value => PlanQuestions.Answer(value.id, choice(Alt.KeepRight), None))
    val result = PlanQuestions(Vector(first, second)).resolved(answers, Map.empty, None)
    assertEquals(result.issues.map(_.issue.id), Vector(second.id, first.id))
    assertEquals(result.remember.map(_._1), Vector(first.id, second.id))
    assertEquals(
      PlanQuestions(Vector(first, second))
        .resolved(Vector.empty, answers.map(answer => answer.issue -> answer.choice).toMap, None)
        .remember,
      Vector.empty
    )
  }

  test("persisted decisions round-trip every alternative and reject malformed arguments"):
    Alt.values.foreach { alternative =>
      val value = choice(alternative)
      assertEquals(Choice.read(value.wire), Right(value))
    }
    assertEquals(Choice.read(PlanQuestions.Text("  map: target  ")), Right(choice(Alt.Map)))
    assertEquals(
      Choice.read(PlanQuestions.Text("file: chapter:part.md")),
      Right(Choice(Alt.File, Some(PlanRelabels.Label("chapter:part.md"))))
    )
    Vector("", "unknown", "Map:target", "map", "map: ", "keep-left:target", "both:").foreach { value =>
      assert(Choice.read(PlanQuestions.Text.read(value)).isLeft)
    }
  private def field: Issue = issue(
    Id("S-field"),
    PlanQuestions.Kind.YearDiffers,
    Vector(Alt.KeepLeft, Alt.KeepRight),
    condition = Some(Condition(gate.id, Alt.Map))
  )
  private def collision: Issue = issue(
    Id("S-collision"),
    PlanQuestions.Kind.CitekeyCollision,
    Vector(Alt.RenameLeft, Alt.RenameRight),
    condition = Some(Condition(gate.id, Alt.Both))
  )

  test("every alternative is visible before a gate is resolved"):
    val result = PlanQuestions(Vector(gate, field, collision)).resolved(Vector.empty, Map.empty, None)
    assertEquals(result.issues.map(_.issue.id), Vector(gate.id, collision.id, field.id))
    assertEquals(result.issues.filter(_.condition.nonEmpty).map(_.issue.id).toSet, Set(field.id, collision.id))
    assertEquals(result.decision(field.id), None)

  test("a mapped gate activates its field question and drops the collision"):
    val answer = PlanQuestions.Answer(gate.id, choice(Alt.Map), None)
    val result = PlanQuestions(Vector(gate, field, collision)).resolved(Vector(answer), Map.empty, None)
    assertEquals(result.issues.map(_.issue.id), Vector(field.id, gate.id))
    assert(result.issues.forall(_.condition.isEmpty))
    assertEquals(result.decision(gate.id), Some(choice(Alt.Map)))
    assertEquals(result.used, Vector(answer))

  test("a supplied answer to a dropped conditional question is reported"):
    val answers = Vector(
      PlanQuestions.Answer(gate.id, choice(Alt.Map), None),
      PlanQuestions.Answer(collision.id, choice(Alt.RenameRight), None)
    )
    val result = PlanQuestions(Vector(gate, field, collision)).resolved(answers, Map.empty, None)
    assertEquals(
      result.errors.flatMap(_.toVector),
      Vector(PlanQuestions.Refused.Conditional(collision.id, collision.condition.get))
    )
    assertEquals(result.used.map(_.issue), Vector(gate.id))

  test("the alternative to a default remains conditional so overriding it reveals no new questions"):
    val automatic =
      issue(gate.id, gate.kind, gate.options, severity = Severity.Default, suggested = Some(choice(Alt.Both)))
    val result = PlanQuestions(Vector(automatic, field, collision)).resolved(Vector.empty, Map.empty, None)
    assertEquals(result.issues.find(_.issue.id == field.id).flatMap(_.condition), field.condition)
    assertEquals(result.issues.find(_.issue.id == collision.id).flatMap(_.condition), None)
    assertEquals(result.decision(field.id), None)

  test("resolutions precede edition policy, remembered choices and defaults"):
    val year = issue(
      Id("S-year"),
      PlanQuestions.Kind.YearDiffers,
      Vector(Alt.KeepLeft, Alt.KeepRight),
      severity = Severity.Default,
      suggested = Some(choice(Alt.KeepLeft))
    )
    val questions = PlanQuestions(Vector(year))
    val remembered = Map(year.id -> choice(Alt.KeepRight))
    def by(answers: Vector[PlanQuestions.Answer], editions: Option[PlanQuestions.Editions]): Option[DecidedBy] =
      questions.resolved(answers, remembered, editions).issues.head.decision.map(_.by)
    assertEquals(
      by(Vector(PlanQuestions.Answer(year.id, choice(Alt.KeepRight), None)), Some(PlanQuestions.Editions.Merge)),
      Some(DecidedBy.Resolution)
    )
    assertEquals(by(Vector.empty, Some(PlanQuestions.Editions.Merge)), Some(DecidedBy.Policy))
    assertEquals(by(Vector.empty, None), Some(DecidedBy.Remembered))
    assertEquals(
      questions.resolved(Vector.empty, Map.empty, None).issues.head.decision.map(_.by),
      Some(DecidedBy.Default)
    )

  test("answers carried out by an earlier apply are distinguished from stale answers"):
    val answer = PlanQuestions.Answer(Id("S-gone"), choice(Alt.KeepLeft), None)
    val questions = PlanQuestions(Vector.empty)
    val applied = questions.resolved(Vector(answer), Map(answer.issue -> answer.choice), None)
    assertEquals(applied.applied, Vector(answer))
    assertEquals(applied.errors, Vector.empty)
    assertEquals(
      questions.resolved(Vector(answer), Map.empty, None).errors.flatMap(_.toVector),
      Vector(PlanQuestions.Refused.Stale(answer.issue))
    )

  test("an unavailable alternative stays unanswered and carries an explicit error"):
    val result = PlanQuestions(Vector(gate)).resolved(
      Vector(PlanQuestions.Answer(gate.id, choice(Alt.Drop), None)),
      Map.empty,
      None
    )
    assertEquals(result.decision(gate.id), None)
    assertEquals(result.errors.flatMap(_.toVector), Vector(PlanQuestions.Refused.Alternative(gate.id, Alt.Drop)))

  test("arguments are required only for the alternatives that use them"):
    val missing = Choice(Alt.Map, None)
    val unexpected = Choice(Alt.Both, Some(PlanRelabels.Label("target")))
    val blank = Choice(Alt.RenameRight, Some(PlanRelabels.Label("  ")))
    Vector(missing, unexpected, blank).foreach(value => assert(value.checked.isLeft))
    val result = PlanQuestions(Vector(gate)).resolved(
      Vector(PlanQuestions.Answer(gate.id, missing, None)),
      Map.empty,
      None
    )
    assertEquals(result.decision(gate.id), None)
    assertEquals(result.errors.flatMap(_.toVector), Vector(PlanQuestions.Refused.Argument(Alt.Map)))
    assertEquals(choice(Alt.Map).wire, PlanQuestions.Text("map:target"))
    assertEquals(choice(Alt.Merge).wire, PlanQuestions.Text("merge"))

  test("generated question permutations retain the same total issue ordering"):
    val questions = Vector(gate, field, collision)
    val expected = PlanQuestions(questions).resolved(Vector.empty, Map.empty, None).issues
    val result = Test.check(
      Test.Parameters.default.withMinSuccessfulTests(100),
      Prop.forAll(Gen.pick(questions.size, questions).map(_.toVector)) { permutation =>
        PlanQuestions(permutation).resolved(Vector.empty, Map.empty, None).issues == expected
      }
    )
    assert(result.passed, result.toString)

  test("issue identity sorts UIDs and changes with revisions and extra identity"):
    val one = EntityId.of[Record](new UUID(0L, 1L))
    val two = EntityId.of[Record](new UUID(0L, 2L))
    def identified(right: Vector[EntityId[Record]], rev: BundlePlan.Rev, extra: PlanQuestions.Text): Id =
      Id.of(
        PlanQuestions.Kind.SameWork,
        Kind.Source,
        right = right,
        left = Vector(two),
        rightRev = rev,
        leftRev = BundlePlan.Rev("left"),
        extra
      )
    val first = identified(Vector(one, two), BundlePlan.Rev("right"), PlanQuestions.Text(""))
    assertEquals(identified(Vector(two, one), BundlePlan.Rev("right"), PlanQuestions.Text("")), first)
    assert(identified(Vector(one, two), BundlePlan.Rev("changed"), PlanQuestions.Text("")) != first)
    assert(identified(Vector(one, two), BundlePlan.Rev("right"), PlanQuestions.Text("alias")) != first)
