package com.histmersion.operations.registry

import io.circe.Json
import munit.FunSuite

final class McpLimitsSuite extends FunSuite:
  private val readOn = "ask for less: the tool's own paging (offset, chars, limit, before) or a narrower filter"

  test("a text within the cap, and any text under no cap, is answered whole"):
    assertEquals(Mcp.ResultMaxChars(500).cut("a" * 500), "a" * 500)
    assertEquals(Mcp.ResultMaxChars(0).cut("a" * 5000), "a" * 5000)
    assertEquals(Mcp.ResultMaxChars(-1).cut("a" * 5000), "a" * 5000)

  test("a longer text is cut at its last line break past half the room, with master's trailer"):
    val text = ("x" * 150 + "\n") * 10
    val room = 1000 - 160 - readOn.length
    val at = text.lastIndexOf('\n', room)
    assertEquals(
      Mcp.ResultMaxChars(1000).cut(text),
      text.substring(0, at) + s"\n\n_…cut at ${at.toString} of ${text.length.toString} characters — ${readOn}_"
    )

  test("a text with no line break in the second half of the room is cut at the room"):
    val text = "y" * 3000
    val room = 1000 - 160 - readOn.length
    assertEquals(
      Mcp.ResultMaxChars(1000).cut(text),
      "y" * room + s"\n\n_…cut at ${room.toString} of 3000 characters — ${readOn}_"
    )

  test("the cut drops the whitespace it ends on"):
    val text = "a" * 100 + "  \n" + "b" * 3000
    val cut = Mcp.ResultMaxChars(400).cut(text)
    assert(cut.startsWith("a" * 100 + "\n\n_…cut at 102 of 3103 characters"), cut)

  test("arguments over the cap are refused with their size; within it, or under no cap, they pass"):
    val arguments = Json.obj("limit" -> Json.fromString("1000000"))
    assertEquals(
      Mcp.ArgumentsMaxChars(10).refusal(arguments),
      Some("the arguments hold 19 characters, more than the server takes")
    )
    assertEquals(Mcp.ArgumentsMaxChars(19).refusal(arguments), None)
    assertEquals(Mcp.ArgumentsMaxChars(0).refusal(arguments), None)
