package com.histmersion
package domain.automation.goals

import domain.automation.agents.RunSteps
import domain.automation.subjects.{Goal, OpenWork, Subject}

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

final class PlanGoalSuite extends FunSuite:
  private val goal = Goal.Slug("zq-goal")
  private val doi = Subject("10.1234/verified")
  private val caps = PlanGoal.Caps(
    subGoals = PlanGoal.Limit(1),
    queries = PlanGoal.Limit(2),
    works = PlanGoal.Limit(1),
    queryChars = PlanGoal.Limit(30)
  )
  private val identifiers = new PlanGoal.Identifiers:
    def doi(value: Subject): Option[Subject] = Option.when(value == PlanGoalSuite.this.doi)(value)
  private val child = OpenWork.SubGoal(
    Subject("zq-child"),
    OpenWork.Text("  Narrow question  "),
    Some(OpenWork.Text(" ")),
    Vector(OpenWork.Text(" evidence "), OpenWork.Text("evidence"), OpenWork.Text(" "))
  )
  private val answer = PlanGoal.Answer(
    OpenWork.Text("  A plan for a synthetic question  "),
    Vector(child),
    Vector(OpenWork.Text("  question   evidence  ")),
    Vector(PlanGoal.Work(doi, OpenWork.Text("  test its claim  ")))
  )

  private def check(value: PlanGoal.Answer, round: RunSteps.Round): Either[RunSteps.Feedback, PlanGoal.Proposed] =
    PlanGoal.check(value, goal, Set.empty, Set.empty, caps, identifiers, round)

  test("a run may reduce the sub-goal limit but never exceed the configured cap"):
    assertEquals(PlanGoal.Limit.capped(None, PlanGoal.Limit(3)), PlanGoal.Limit(3))
    assertEquals(PlanGoal.Limit.capped(Some(PlanGoal.Limit(0)), PlanGoal.Limit(3)), PlanGoal.Limit(0))
    assertEquals(PlanGoal.Limit.capped(Some(PlanGoal.Limit(-2)), PlanGoal.Limit(3)), PlanGoal.Limit(0))
    assertEquals(PlanGoal.Limit.capped(Some(PlanGoal.Limit(5)), PlanGoal.Limit(3)), PlanGoal.Limit(3))

  test("valid plans trim text and deduplicate tags and identifiers"):
    val proposed = check(answer.modify(_.works).using(works => works ++ works), RunSteps.Round.More)
      .fold(why => fail(why.toString), identity)
    assertEquals(proposed.rationale, OpenWork.Text("A plan for a synthetic question"))
    assertEquals(proposed.subGoals.map(_.title), Vector(OpenWork.Text("Narrow question")))
    assertEquals(proposed.subGoals.flatMap(_.notes), Vector.empty)
    assertEquals(proposed.subGoals.flatMap(_.tags), Vector(OpenWork.Text("evidence")))
    assertEquals(proposed.queries, Vector(OpenWork.Text("question evidence")))
    assertEquals(proposed.works, Vector(PlanGoal.Work(doi, OpenWork.Text("test its claim"))))
    assertEquals(proposed.dropped, Vector.empty)

  test("taken slugs including aliases, self, duplicate children and linked queries are dropped without retry"):
    val value = answer
      .modify(_.subGoals)
      .setTo(Vector(child, child, child.modify(_.slug).setTo(Subject.lift.carried(goal))))
      .modify(_.queries)
      .setTo(Vector(OpenWork.Text("ALREADY linked"), OpenWork.Text("new query"), OpenWork.Text("NEW QUERY")))
    val proposed = PlanGoal
      .check(
        value,
        goal,
        Set(Goal.Slug("zq-child")),
        Set(OpenWork.Text("already linked")),
        caps,
        identifiers,
        RunSteps.Round.More
      )
      .fold(why => fail(why.toString), identity)
    assertEquals(proposed.subGoals, Vector.empty)
    assertEquals(proposed.queries, Vector(OpenWork.Text("new query")))
    assertEquals(proposed.dropped.size, 4)

  test("L3: two sub-goals differing only by surrounding space are one sub-goal; the second is dropped"):
    val spaced = child.modify(_.slug).setTo(Subject(" zq-child "))
    val proposed = PlanGoal
      .check(
        answer.modify(_.subGoals).setTo(Vector(child, spaced)),
        goal,
        Set.empty,
        Set.empty,
        caps.modify(_.subGoals).setTo(PlanGoal.Limit(2)),
        identifiers,
        RunSteps.Round.More
      )
      .fold(why => fail(why.toString), identity)
    assertEquals(proposed.subGoals.map(_.slug), Vector(Subject("zq-child")))
    assertEquals(proposed.dropped.size, 1)

  test("fixable invalid slug, title, DOI, query and rationale request a retry"):
    val invalid = Vector(
      answer.modify(_.rationale).setTo(OpenWork.Text(" ")),
      answer.modify(_.subGoals).setTo(Vector(child.modify(_.slug).setTo(Subject("Invalid slug!")))),
      answer.modify(_.subGoals).setTo(Vector(child.modify(_.title).setTo(OpenWork.Text(" ")))),
      answer.modify(_.works).setTo(Vector(PlanGoal.Work(Subject("invented"), OpenWork.Text("why")))),
      answer.modify(_.queries).setTo(Vector(OpenWork.Text(" "))),
      answer.modify(_.queries).setTo(Vector(OpenWork.Text("a query far longer than the configured maximum length"))),
      answer.modify(_.queries).setTo(Vector(OpenWork.Text("one"), OpenWork.Text("two"), OpenWork.Text("three"))),
      PlanGoal.Answer(OpenWork.Text("why"), Vector.empty, Vector.empty, Vector.empty)
    )
    invalid.foreach(value => assert(check(value, RunSteps.Round.More).isLeft))

  test("last round salvages valid entries within caps and retains every refusal as a dropped reason"):
    val value = answer
      .modify(_.subGoals)
      .using(_ :+ child.modify(_.slug).setTo(Subject("zq-other")))
      .modify(_.queries)
      .setTo(Vector(OpenWork.Text("one"), OpenWork.Text("two"), OpenWork.Text("three")))
      .modify(_.works)
      .using(_ :+ PlanGoal.Work(Subject("invented"), OpenWork.Text("why")))
    assert(check(value, RunSteps.Round.More).isLeft)
    val proposed = check(value, RunSteps.Round.Last).fold(why => fail(why.toString), identity)
    assertEquals(proposed.subGoals.size, 1)
    assertEquals(proposed.queries.size, 2)
    assertEquals(proposed.works.size, 1)
    assertEquals(proposed.dropped.size, 3)
