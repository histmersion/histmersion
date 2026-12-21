package com.histmersion
package util.jobs.stored

import util.jobs.RunJobs

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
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

  test("canonical entries retain every structured value through a JSONB-style field and number reorder"):
    val first =
      """[{"group":"Run","case":"Halted","data":{"why":{"data":{"n":1.00},"text":"x","case":"Silent","group":"Run"},"cause":"Stalled"},"text":"stalled: x"}]"""
    val second =
      """[{"case":"Halted","data":{"cause":"Stalled","why":{"case":"Silent","data":{"n":1},"group":"Run","text":"x"}},"text":"stalled: x","group":"Run"}]"""
    assertEquals(StoredEntry.canonical(first), StoredEntry.canonical(second))
    val entries = StoredEntry.entries(first).getOrElse(fail("the existing structured problem was refused"))
    assertEquals(entries.head.group, StoredEntry.Group("Run"))
    assertEquals(entries.head.`case`, StoredEntry.Case("Halted"))
    assertEquals(entries.head.data.asObject.flatMap(_("cause")), Some(Json.fromString("Stalled")))
    assertEquals(entries.head.text, StoredEntry.Text("stalled: x"))

  test("an absent field or a null entry or discriminator is refused without replacing the document"):
    Vector(
      "[]",
      "[null]",
      "[{}]",
      """[{"group":null,"case":"Halted","data":{},"text":"x"}]""",
      """[{"group":"Run","case":null,"data":{},"text":"x"}]""",
      """[{"group":"Run","case":"Halted","data":{},"text":null}]"""
    ).foreach(document => assertEquals(StoredEntry.entries(document), None))

  test("writing an entry keeps its nested data and text rather than flattening it to a message"):
    val entry = StoredEntry(
      StoredEntry.Group("Run"),
      StoredEntry.Case("Paused"),
      readFromString[Json]("""{"why":{"step":3},"reason":"Requested"}"""),
      StoredEntry.Text("paused on request")
    )
    val written = StoredEntry.written(Vector(entry))
    val read = StoredEntry.entries(RunJobs.Entries.text(written)).getOrElse(fail("the written entry was unreadable"))
    assertEquals(read.head.data.asObject.flatMap(_("reason")), Some(Json.fromString("Requested")))
    assertEquals(read.head.text, entry.text)
