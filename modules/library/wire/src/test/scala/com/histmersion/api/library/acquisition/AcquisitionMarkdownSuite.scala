package com.histmersion
package api.library.acquisition

import kernel.boundary.text.Show.shown

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import munit.FunSuite

final class AcquisitionMarkdownSuite extends FunSuite:
  private def item(
      id: Worklist.Id,
      text: Worklist.Text,
      topic: Option[Worklist.Topic],
      status: Worklist.Status
  ): Worklist =
    Worklist(
      id = id,
      list = Worklist.Name("acquire"),
      text = text,
      topic = topic,
      status = status,
      reason = None,
      createdAt = None,
      doneAt = None,
      goal = None,
      createdBy = None,
      closedBy = None,
      creator = None,
      actor = None
    )

  test("marking and queue operations render through their single catalogue"):
    assertEquals(
      AcquisitionOperations
        .markdown(
          AcquisitionOperations.Mark,
          Candidate.Mark(Vector(Candidate.Id(1L)), Candidate.State("seen")),
          Candidate.Marked(Candidate.State("seen"), Candidate.Count(1))
        )
        .shown,
      "1 candidate(s) marked seen."
    )
    val added = item(Worklist.Id(3), Worklist.Text("Get a synthetic atlas"), None, Worklist.Status("open"))
    assert(
      AcquisitionOperations
        .markdown(AcquisitionOperations.Add, Worklist.New(added.text, None, None, None, None, None, None), added)
        .shown
        .contains("#3")
    )

  test("wire records preserve null optionals and present empty collections"):
    val page = Candidate.Listed(None, Candidate.State("new"), Vector.empty, Vector.empty, Candidate.Offset(0), None)
    val document = writeToString(page)
    assertEquals(readFromString[Candidate.Listed](document), page)
    assert(document.contains("\"candidates\":[]"), document)
    assert(document.contains("\"counts\":[]"), document)
    assert(document.contains("\"goal\":null"), document)
    val input = readFromString[Worklist.New]("{\"text\":\"Synthetic item\"}")
    assertEquals(input.topic, None)
    assertEquals(input.status, None)
