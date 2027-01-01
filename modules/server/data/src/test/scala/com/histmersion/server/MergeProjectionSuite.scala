package com.histmersion
package server

import api.data.exchange.Merge as WireMerge
import util.data.exchange.{Bundle, Diff3, MergeEncoding, MergePlanner, PlanQuestions, PlanRelabels, Resolution, Session}

import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
import hearth.kindlings.jsoniterjson.{Json, JsonObject}
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import munit.FunSuite

import java.time.Instant

final class MergeProjectionSuite extends FunSuite:
  private def encoding: MergeEncoding = MergeEncoding(ResearchAnswers())

  private def optionalFields(actual: Json, expected: Json, path: String): Json =
    (actual.asObject, expected.asObject) match
      case (Some(found), Some(wanted)) =>
        assertEquals(found.fields.map(_._1).toSet -- wanted.fields.map(_._1).toSet, Set.empty, path)
        Json.Obj(JsonObject(wanted.fields.map { (name, value) =>
          val field = found(name) match
            case Some(present) => optionalFields(actual = present, expected = value, s"$path.$name")
            case None          =>
              value match
                case Json.Null => Json.Null
                case other     => fail(s"$path.$name is missing: ${writeToString(other)}")
          name -> field
        }))
      case _ =>
        (actual.asArray, expected.asArray) match
          case (Some(found), Some(wanted)) =>
            assertEquals(found.size, wanted.size, path)
            Json.fromValues(found.zip(wanted).zipWithIndex.map { case ((found, wanted), index) =>
              optionalFields(actual = found, expected = wanted, s"$path[$index]")
            })
          case _ if path == "plan.asOf" =>
            (actual.asString, expected.asString) match
              case (Some(found), Some(wanted)) =>
                assertEquals(Instant.parse(found), Instant.parse(wanted))
                expected
              case _ => actual
          case _ => actual

  Vector("main", "findings", "score").foreach { family =>
    test(s"$family planning projects every field from the proven planner view without reordering arrays"):
      val fixture = MergeOracleFixture()
      val frames = family match
        case "main"     => fixture.foreign -> fixture.local
        case "findings" => fixture.findingFrames
        case "score"    => fixture.edgeFrames
        case other      => fail(other)
      val request = fixture.request(frames._1)
      val result = fixture.accepted(
        MergePlanner.decide(
          fixture.input(
            request,
            incoming = frames._1,
            here = frames._2,
            history = if family == "score" then Map.empty else fixture.ledger
          ),
          request.answers,
          request.editions
        )
      )
      assertEquals(result.problems, Vector.empty)
      assertEquals(result.issues.errors, Vector.empty)
      val selected = Resolution(Vector.empty, None, Some(request.manifest.bundleId))
      val projected = encoding.plan(result, selected)
      val actual = DataOracle.json(writeToString(projected)).asObject.getOrElse(fail("the plan is not an object"))
      assertEquals(actual("template").flatMap(_.asString), Some(Resolution.Text.template(result, selected).toString))
      assertEquals(actual("ok").flatMap(_.asBoolean), Some(true))
      val legacy = Json.Obj(JsonObject(actual.fields.filterNot((name, _) => Set("template", "ok")(name))))
      val expected = MergeOracleView.plan(result, Vector.empty)
      assertEquals(
        writeToString(OracleAnswer.sorted(optionalFields(actual = legacy, expected = expected, "plan"))),
        writeToString(OracleAnswer.sorted(expected))
      )
  }

  test("resolution and session projections retain complete answers instead of dropping text or bundle identity"):
    val fixture = MergeOracleFixture()
    val current = Resolution(
      Vector(
        PlanQuestions.Answer(
          PlanQuestions.Id("O-file"),
          PlanQuestions.Choice(PlanQuestions.Alternative.File, Some(PlanRelabels.Label("ę/part.md"))),
          Some(Diff3.Text("ę😀\n\n"))
        )
      ),
      Some(PlanQuestions.Editions.Separate),
      Some(fixture.request(fixture.foreign).manifest.bundleId)
    )
    assertEquals(encoding.resolution(encoding.resolution(current)), Right(current))
    val session =
      Session(Bundle.Digest("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"), current, None)
    val response = encoding.session(session)
    assertEquals(encoding.resolution(response.resolutions), Right(current))
    assertEquals(response.updatedAt, None)

  test("resolution projection keeps every invalid choice and never returns a partial selection"):
    val value = WireMerge.Resolution(
      Vector(
        WireMerge.Answer(WireMerge.Issue.Id("S-unknown"), WireMerge.Text("unknown"), None),
        WireMerge.Answer(WireMerge.Issue.Id("O-argument"), WireMerge.Text("file"), None),
        WireMerge.Answer(WireMerge.Issue.Id("S-valid"), WireMerge.Text("keep-right"), None)
      ),
      WireMerge.Policy(None),
      None
    )
    assertEquals(encoding.resolution(value).swap.toOption.map(_.length), Some(2))
