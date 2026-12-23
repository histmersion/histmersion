package com.histmersion
package domain.library.workflows.enrich

import api.library.agents.EnrichmentAnswer
import domain.automation.models.{Answer, Message}
import domain.library.workflows.EnrichmentCheck

import munit.FunSuite

final class PlannerAnswersSuite extends FunSuite:
  private def fixed[A](value: A, schema: Answer.Shape): Answer[A] = new Answer[A]:
    def shape: Answer.Shape = schema
    def decode(text: Message.Text): Either[Answer.Decoding, A] =
      val _ = text
      Right(value)

  test("classification normalizes absent collections at the model boundary"):
    val raw = EnrichmentAnswer.Classification(
      EnrichmentAnswer.Text("tin"),
      topics = None,
      regions = None,
      tags = None,
      period = None,
      EnrichmentAnswer.Text("current"),
      EnrichmentAnswer.Text("the source")
    )
    val answer = Planner.classification(fixed(raw, Planner.classificationShape)).decode(Message.Text.empty)
    assertEquals(answer.map(_.topics), Right(Vector.empty))
    assertEquals(answer.map(_.regions), Right(Vector.empty))
    assertEquals(answer.map(_.tags), Right(Vector.empty))

  test("findings normalize absent lists and proposal tags without dropping supplied proposals"):
    val empty =
      Planner.findings(fixed(EnrichmentAnswer.Findings(None), Planner.findingsShape)).decode(Message.Text.empty)
    assertEquals(empty, Right(EnrichmentCheck.Findings(Vector.empty)))
    val finding = EnrichmentAnswer.Finding(
      claim = EnrichmentAnswer.Text("tin"),
      quote = EnrichmentAnswer.Text("tin"),
      place = None,
      placeKind = None,
      start = None,
      end = None,
      periodName = None,
      tags = None,
      confidence = EnrichmentAnswer.Text("high")
    )
    val supplied = Planner
      .findings(fixed(EnrichmentAnswer.Findings(Some(Vector(finding))), Planner.findingsShape))
      .decode(Message.Text.empty)
    assertEquals(supplied.map(_.findings.size), Right(1))
    assertEquals(supplied.map(_.findings.flatMap(_.tags)), Right(Vector.empty))
