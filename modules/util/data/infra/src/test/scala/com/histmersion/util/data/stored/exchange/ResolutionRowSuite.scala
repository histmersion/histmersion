package com.histmersion
package util.data.stored.exchange

import util.data.exchange.{Bundle, Diff3, PlanQuestions, PlanRelabels, Resolution}

import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}

final class ResolutionRowSuite extends FunSuite:
  test("stored resolutions round-trip full text and retain the schema's empty object"):
    val value = Resolution(
      Vector(
        PlanQuestions.Answer(
          PlanQuestions.Id("O-text"),
          PlanQuestions.Choice(PlanQuestions.Alternative.File, Some(PlanRelabels.Label("part.md"))),
          Some(Diff3.Text("body\n\n"))
        )
      ),
      Some(PlanQuestions.Editions.Merge),
      None
    )
    assertEquals(ResolutionRow.Json.parsed(ResolutionRow.Json.of(value)), Right(value))
    assertEquals(ResolutionRow.Json.parsed(ResolutionRow.Json("{}")), Right(Resolution.empty))

  test("malformed or unknown stored fields refuse instead of becoming empty sessions"):
    Vector(
      ResolutionRow.Json("{"),
      ResolutionRow.Json("[]"),
      ResolutionRow.Json("null"),
      ResolutionRow.Json("{\"unknown\":1}"),
      ResolutionRow.Json("{\"resolve\":\"wrong\"}"),
      ResolutionRow.Json("{\"policy\":{\"editions\":\"unknown\"}}"),
      ResolutionRow.Json("{\"policy\":{\"unknown\":true}}"),
      ResolutionRow.Json("{\"resolve\":[{\"issue\":\"S-x\",\"decision\":\"map:\"}]}"),
      ResolutionRow.Json("{\"resolve\":[{\"issue\":\"S-x\",\"decision\":\"unknown\"}]}"),
      ResolutionRow.Json("{\"resolve\":[{\"issue\":\"S-x\",\"decision\":\"keep-left\",\"unknown\":1}]}")
    ).foreach { json =>
      assert(ResolutionRow.Json.parsed(json).isLeft, json.toString)
      val session = SessionRow(
        Bundle.Digest("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"),
        json,
        Bundle.Time.now(Clock.fixed(Instant.EPOCH, ZoneOffset.UTC))
      )
      assert(session.model.isLeft, json.toString)
    }
