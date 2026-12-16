package com.histmersion
package server

import kernel.Newtype
import util.data.exchange.{BundlePlan, MergePlanner, PlanQuestions}

import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

import java.time.Instant

final class MergePlanOracleSuite extends FunSuite:
  final private case class Answer(kind: Option[PlanQuestions.Kind], label: String, choice: String)
  private enum Family derives CanEqual:
    case Main, Findings, Score
  private enum Dynamic:
    case Static, NearMerge, MappedNearMerge, NearBoth, GateMap, GateBoth
  final private case class Scenario(
      name: String,
      answers: Vector[Answer],
      editions: Option[PlanQuestions.Editions],
      family: Family = Family.Main,
      dynamic: Dynamic = Dynamic.Static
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
        None
      ),
      Scenario(
        "the fixture, a citekey taken here and a map to another source's citekey",
        Vector(
          Answer(Some(CitekeyCollision), label = "smith2019_ritual", choice = "rename-right:kuhrt1995_ancient"),
          Answer(Some(SameWork), label = "page2024_history", choice = "map:guterbock1997_hittite")
        ),
        None
      ),
      Scenario(
        "the fixture, a citekey taken in the bundle, a map under the bundle's",
        Vector(
          Answer(Some(CitekeyCollision), label = "smith2019_ritual", choice = "rename-left:latacz2023_troy"),
          Answer(Some(SameWork), label = "page2024_history", choice = "map:page2024_history")
        ),
        None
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
        Dynamic.GateBoth
      )
    )

  scenarios.foreach { scenario =>
    test(scenario.name) {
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
      val block = DataOracle.resource("merge/plans.txt").split("(?m)^=== ").find(_.startsWith(scenario.name + "\n")).get
      val expectedRows = block.split("-- rows\n")(1).split("-- needs apply\n")(0).trim
      assertEquals(MergeOracleView.wanted(result), block.linesIterator.drop(1).take(2).toVector)
      val actualRows = result.rows
        .map { row =>
          val line = row.line
          s"Row(${line.kind.toString},${line.foreign.toString},${line.uid.toString},${Text.raw(line.label)},${Text.raw(line.foreignRev)},${Text.raw(line.rev)},${row.localRev.map(Text.raw(_)).toString},${row.decision.toString},${line.presence == BundlePlan.Presence.Deleted})"
        }
        .mkString("\n")
      assertEquals(actualRows, expectedRows)
      assertEquals(
        Text.raw(result.hash),
        DataOracle.text(DataOracle.json(block.split("-- plan\n")(1).split("-- rows\n")(0)), "planHash")
      )
      val expectedPlan = DataOracle.json(block.split("-- plan\n")(1).split("-- rows\n")(0))
      val actualPlan = MergeOracleView.plan(result, request.answers)
      same(actual = actualPlan, expected = expectedPlan, path = "plan")
      val sections = block
        .split("(?m)^-- ")
        .toVector
        .drop(1)
        .map { part =>
          val lines = part.linesIterator.toVector
          lines.head -> lines.tail.reverse.dropWhile(_.isEmpty).reverse
        }
        .toMap
      assertEquals(
        sections.keySet,
        MergeOracleView.effects(result).keySet ++ Set("plan", "rows", "apply: tally", "final lines")
      )
      MergeOracleView.effects(result).toVector.sortBy(_._1).foreach { (section, actual) =>
        assertEquals(actual, sections(section), section)
      }
      same(
        actual = MergeOracleView.tally(result),
        expected = DataOracle.json(sections("apply: tally").mkString("\n")),
        path = "apply.tally"
      )
      val finalLines = block
        .split("-- final lines\n")(1)
        .trim
        .linesIterator
        .map { line =>
          val at = line.indexOf(' ')
          line.take(at) -> DataOracle.json(line.drop(at + 1))
        }
        .toVector
      val actualLines = MergeOracleView.lines(result)
      assertEquals(actualLines.map(_._1), finalLines.map(_._1), "final entry order")
      actualLines.zip(finalLines).zipWithIndex.foreach { case (((_, actual), (_, expected)), index) =>
        same(actual = actual, expected = expected, path = s"final[$index]")
      }
      val rendered = MergeOracleView.render(scenario.name, result, request.answers)
      assertEquals(rendered, "=== " + block, "the complete recorded section")
      assertEquals(
        DataOracle.replaySection(answer = "merge/plans.txt", "=== " + scenario.name, actual = rendered),
        Right(rendered)
      )
    }
  }

  test("every recorded scenario has an executable replay") {
    val headings =
      DataOracle.resource("merge/plans.txt").linesIterator.filter(_.startsWith("=== ")).map(_.drop(4)).toVector
    assertEquals(scenarios.map(_.name), headings)
  }

  private def same(actual: Json, expected: Json, path: String): Unit =
    expected.asObject match
      case Some(fields) =>
        assertEquals(actual.asObject.map(_.fields.map(_._1).toSet), Some(fields.fields.map(_._1).toSet), path)
        fields.fields.foreach((key, value) =>
          same(actual = DataOracle.field(actual, key), expected = value, path = s"$path.$key")
        )
      case None =>
        expected.asArray match
          case Some(values) =>
            assertEquals(actual.asArray.map(_.size), Some(values.size), path)
            actual.asArray.get.zip(values).zipWithIndex.foreach { case ((one, other), index) =>
              same(actual = one, expected = other, path = s"$path[$index]")
            }
          case None if Vector(".updatedAt", ".createdAt", ".deletedAt").exists(path.endsWith) =>
            assertEquals(actual.asString.map(Instant.parse), expected.asString.map(Instant.parse), path)
          case None => assertEquals(actual, expected, path)

  private object Text extends Newtype[String, Pure]:
    def of(value: String): T = carry(value)
    def raw[A, C](value: A)(using Newtype.Lift[A, String, C]): String = unwrap(lift.carried(value))
