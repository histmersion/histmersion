package com.histmersion.util.jobs.stored

import hearth.kindlings.jsoniterjson.Json
import munit.FunSuite

final class StoredEntrySuite extends FunSuite:
  private val interrupted =
    """{"group": "Run", "case": "Interrupted", "data": {}, "text": "interrupted by a restart"}"""
  private val unrecognised =
    """{"group": "Stored", "case": "Unrecognised", "data": {"text": "boom: 42"}, "text": "boom: 42"}"""

  test("a stored error is a non-empty array of entries, each its group, case, data and text"):
    assertEquals(
      StoredEntry.entries(s"[$interrupted, $unrecognised]"),
      Some(
        Vector(
          StoredEntry(
            StoredEntry.Group("Run"),
            StoredEntry.Case("Interrupted"),
            Json.obj(),
            StoredEntry.Text("interrupted by a restart")
          ),
          StoredEntry(
            StoredEntry.Group("Stored"),
            StoredEntry.Case("Unrecognised"),
            Json.obj("text" -> Json.fromString("boom: 42")),
            StoredEntry.Text("boom: 42")
          )
        )
      )
    )

  test("anything else is unreadable, never a default"):
    List(
      "[]",
      interrupted,
      "\"interrupted by a restart\"",
      """[{"group": "Run", "case": "Interrupted", "text": "x"}]""",
      """[{"group": 1, "case": "Interrupted", "data": {}, "text": "x"}]""",
      "not json"
    ).foreach(document => assertEquals(StoredEntry.entries(document), None, document))
