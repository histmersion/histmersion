package com.histmersion
package server

import kernel.Newtype
import util.data.exchange.{MergePlanner, PlanQuestions}

import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

final class MergePlanScenariosSuite extends FunSuite:
  final private case class Answer(kind: Option[PlanQuestions.Kind], label: String, choice: String)
  private enum Family(val unanswered: String) derives CanEqual:
    case Main extends Family("the fixture, nothing decided")
    case Findings extends Family("findings, nothing decided")
    case Score extends Family("the score's edge cases, nothing decided")
  private enum Dynamic:
    case Static, NearMerge, MappedNearMerge, NearBoth, GateMap, GateBoth
  final private case class Scenario(
      name: String,
      answers: Vector[Answer],
      editions: Option[PlanQuestions.Editions],
      family: Family = Family.Main,
      dynamic: Dynamic = Dynamic.Static,
      refused: Boolean = false,
      refusals: Int = 0
  )
  private def answered: Vector[Answer] =
    import PlanQuestions.Kind.*
    Vector(
      Answer(Some(SameWork), label = "page2024_history", choice = "map:page1959_history"),
      Answer(Some(CitekeyCollision), label = "smith2019_ritual", choice = "rename-right:smith2019_ritualkingship"),
      Answer(Some(DoiDiffers), label = "kuhrt1995_near", choice = "keep-right"),
      Answer(Some(BodyDiffers), label = "kuhrt1995_near", choice = "keep-right"),
      Answer(Some(NotesDiffers), label = "guterbock1997_perspectives", choice = "concat"),
      Answer(Some(StatusDiffers), label = "bryce2005_kingdom", choice = "keep-right"),
      Answer(Some(AliasConflict), label = "harrison1903_prolegomena", choice = "keep-left"),
      Answer(Some(BodyDiffers), label = "olsen2015_penelope", choice = "keep-right")
    )
  private def scenarios: Vector[Scenario] =
    import PlanQuestions.Kind.*
    Vector(
      Scenario("the fixture, nothing decided", Vector.empty, None),
      Scenario("the fixture, every question answered", answered, None),
      Scenario(
        "the fixture, every question answered and the year kept right",
        answered :+ Answer(Some(YearDiffers), label = "page2024_history", choice = "keep-right"),
        None
      ),
      Scenario(
        "the fixture, the gate answered both, the collision renamed left",
        Vector(
          Answer(Some(SameWork), label = "page2024_history", choice = "both"),
          Answer(Some(CitekeyCollision), label = "smith2019_ritual", choice = "rename-left:smith2019_ritual_aegean")
        ),
        None
      ),
      Scenario(
        "the fixture, an invalid citekey, a bad map and a stale id",
        Vector(
          Answer(Some(CitekeyCollision), label = "smith2019_ritual", choice = "rename-right:Smith-2019"),
          Answer(Some(SameWork), label = "page2024_history", choice = "map:nonsense"),
          Answer(None, label = "S-00000000", choice = "keep-left")
        ),
        None,
        refused = true
      ),
      Scenario(
        "the fixture, a citekey taken here and a map to another source's citekey",
        Vector(
          Answer(Some(CitekeyCollision), label = "smith2019_ritual", choice = "rename-right:kuhrt1995_ancient"),
          Answer(Some(SameWork), label = "page2024_history", choice = "map:guterbock1997_hittite")
        ),
        None,
        refused = true
      ),
      Scenario(
        "the fixture, a citekey taken in the bundle, a map under the bundle's",
        Vector(
          Answer(Some(CitekeyCollision), label = "smith2019_ritual", choice = "rename-left:latacz2023_troy"),
          Answer(Some(SameWork), label = "page2024_history", choice = "map:page2024_history")
        ),
        None,
        refusals = 1
      ),
      Scenario("the fixture, editions merged", Vector.empty, Some(PlanQuestions.Editions.Merge)),
      Scenario("the fixture, editions separate", Vector.empty, Some(PlanQuestions.Editions.Separate)),
      Scenario("findings, nothing decided", Vector.empty, None, Family.Findings),
      Scenario(
        "findings, the near duplicates merged, the gate mapped, the collision renamed",
        Vector.empty,
        None,
        Family.Findings,
        Dynamic.NearMerge
      ),
      Scenario(
        "findings, the gate mapped, every near duplicate merged",
        Vector.empty,
        None,
        Family.Findings,
        Dynamic.MappedNearMerge
      ),
      Scenario(
        "findings, the gate both, the near duplicates kept both",
        Vector.empty,
        None,
        Family.Findings,
        Dynamic.NearBoth
      ),
      Scenario("the score's edge cases, nothing decided", Vector.empty, None, Family.Score),
      Scenario("the score's edge cases, every gate mapped to ours", Vector.empty, None, Family.Score, Dynamic.GateMap),
      Scenario(
        "the score's edge cases, every gate both, editions separate",
        Vector.empty,
        Some(PlanQuestions.Editions.Separate),
        Family.Score,
        Dynamic.GateBoth,
        refusals = 3
      )
    )

  final private case class Planned(
      scenario: Scenario,
      first: MergePlanner.Result,
      request: MergePlanner.Request,
      result: MergePlanner.Result,
      again: MergePlanner.Result
  )

  private lazy val outcomes: Map[String, Planned] = scenarios.map(scenario => scenario.name -> plan(scenario)).toMap

  private def plan(scenario: Scenario): Planned =
    val fixture = MergeOracleFixture()
    val frames: (fixture.Frame, fixture.Frame) = scenario.family match
      case Family.Main     => fixture.foreign -> fixture.local
      case Family.Findings => fixture.findingFrames
      case Family.Score    => fixture.edgeFrames
    val incoming = frames._1
    val here = frames._2
    val history = if scenario.family == Family.Score then fixture.ledger.empty else fixture.ledger
    val initial = fixture.request(incoming)
    def planned(request: MergePlanner.Request): MergePlanner.Result = fixture.accepted(
      MergePlanner.decide(
        fixture.input(request, incoming = incoming, here = here, history = history),
        request.answers,
        request.editions
      )
    )
    val first = planned(initial)
    def answer(seed: Answer): PlanQuestions.Answer =
      val answer = seed
      val id = answer.kind match
        case None       => PlanQuestions.Id.lift.carried(Text.of(answer.label))
        case Some(kind) =>
          first.issues.issues
            .find(value =>
              value.issue.kind == kind &&
                value.issue.right.exists(side => Text.raw(side.label) == answer.label)
            )
            .get
            .issue
            .id
      PlanQuestions.Answer(
        id,
        fixture.accepted(PlanQuestions.Choice.read(PlanQuestions.Text.lift.carried(Text.of(answer.choice)))),
        None
      )
    def near(plan: MergePlanner.Result, choice: PlanQuestions.Alternative): Vector[PlanQuestions.Answer] =
      plan.issues.issues
        .filter(_.issue.kind == PlanQuestions.Kind.FindingNearDuplicate)
        .map(value => PlanQuestions.Answer(value.issue.id, PlanQuestions.Choice(choice, None), None))
    def page(choice: String): PlanQuestions.Answer =
      answer(Answer(Some(PlanQuestions.Kind.SameWork), label = "page2024_history", choice = choice))
    val dynamic = scenario.dynamic match
      case Dynamic.Static    => Vector.empty
      case Dynamic.NearMerge =>
        near(first, PlanQuestions.Alternative.Merge) ++ Vector(
          page("map:page1959_history"),
          answer(
            Answer(
              Some(PlanQuestions.Kind.CitekeyCollision),
              label = "smith2019_ritual",
              choice = "rename-right:smith2019_ritualkingship"
            )
          )
        )
      case Dynamic.MappedNearMerge =>
        val mapped = page("map:page1959_history")
        Vector(mapped) ++ near(
          planned(initial.modify(_.answers).setTo(Vector(mapped))),
          PlanQuestions.Alternative.Merge
        )
      case Dynamic.NearBoth => Vector(page("both")) ++ near(first, PlanQuestions.Alternative.Both)
      case Dynamic.GateMap  =>
        first.issues.issues
          .filter(_.issue.kind == PlanQuestions.Kind.SameWork)
          .flatMap(value =>
            value.issue.left.map(left =>
              PlanQuestions
                .Answer(value.issue.id, PlanQuestions.Choice(PlanQuestions.Alternative.Map, Some(left.label)), None)
            )
          )
      case Dynamic.GateBoth =>
        first.issues.issues
          .filter(_.issue.kind == PlanQuestions.Kind.SameWork)
          .map(value =>
            PlanQuestions.Answer(value.issue.id, PlanQuestions.Choice(PlanQuestions.Alternative.Both, None), None)
          )
    val request = initial
      .modify(_.answers)
      .setTo(scenario.answers.map(answer) ++ dynamic)
      .modify(_.editions)
      .setTo(scenario.editions)
    val result = planned(request)
    Planned(scenario, first = first, request, result = result, again = planned(request))

  scenarios.foreach { scenario =>
    test(s"${scenario.name}: replanning is identical, rows are unique, answers become decisions or are refused") {
      val run = outcomes(scenario.name)
      assertEquals(run.again.hash, run.result.hash)
      assertEquals(view(run.again), view(run.result))
      val identities = run.result.rows.map(row => (row.line.kind, row.line.foreign))
      assertEquals(identities.distinct, identities)
      if scenario.refused then
        val unanswered = outcomes(scenario.family.unanswered)
        assertEquals(run.result.issues.errors.size, run.request.answers.size, run.result.issues.errors)
        assertEquals(run.result.issues.used, Vector.empty)
        assertEquals(run.result.hash, unanswered.result.hash)
        assertEquals(view(run.result), view(unanswered.result))
      else
        assertEquals(run.result.issues.errors.size, scenario.refusals, run.result.issues.errors)
        val undecided =
          run.request.answers.filterNot(answer => run.result.issues.decision(answer.issue).contains(answer.choice))
        assertEquals(undecided.size, scenario.refusals, undecided)
        assertEquals(run.result.issues.used.size, run.request.answers.size - scenario.refusals)
        if run.request.answers.nonEmpty || run.request.editions.nonEmpty then
          assertNotEquals(run.result.hash, run.first.hash)
    }
  }

  test("the plan hash identifies the plan: equal plans share it, different plans never do") {
    val planned = scenarios.map(scenario => outcomes(scenario.name).result)
    val byHash = planned.groupBy(result => Text.raw(result.hash)).view.mapValues(_.map(view).distinct.size).toMap
    assert(byHash.values.forall(_ == 1), byHash)
    val byView = planned.groupBy(view).view.mapValues(_.map(result => Text.raw(result.hash)).distinct.size).toMap
    assert(byView.values.forall(_ == 1), byView.values)
    assert(byHash.size > scenarios.count(!_.refused) - 1, byHash.keySet)
  }

  test("a different answer to one question changes the plan and its hash") {
    val base = scenarios(1)
    val variant = Scenario(
      base.name + ", the notes kept here",
      base.answers.map(seed =>
        if seed.kind.contains(PlanQuestions.Kind.NotesDiffers) then
          Answer(seed.kind, label = seed.label, choice = "keep-left")
        else seed
      ),
      None
    )
    val answered = outcomes(base.name).result
    val changed = plan(variant).result
    assertNotEquals(view(changed), view(answered))
    assertNotEquals(changed.hash, answered.hash)
  }

  private def view(result: MergePlanner.Result): Vector[String] =
    MergeOracleView.wanted(result) ++ MergeOracleView.rows(result) ++
      MergeOracleView
        .effects(result)
        .toVector
        .sortBy(_._1)
        .map(section => s"${section._1}: ${section._2.mkString("; ")}") ++
      Vector(writeToString(MergeOracleView.tally(result))) ++
      MergeOracleView.lines(result).map((name, json) => s"$name ${writeToString(json)}")

  private object Text extends Newtype[String, Pure]:
    def of(value: String): T = carry(value)
    def raw[A, C](value: A)(using Newtype.Lift[A, String, C]): String = unwrap(lift.carried(value))
