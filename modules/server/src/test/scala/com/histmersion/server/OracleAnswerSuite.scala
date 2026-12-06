package com.histmersion.server

import munit.FunSuite

final class OracleAnswerSuite extends FunSuite:
  private def answer = OracleAnswer(Map("01a2440b-6554-7db1-b191-59a2ab5799f8" -> "place:zq_land"))

  test("a JSON answer is laid out as master's oracle files are: keys sorted, two spaces, empty collections opened"):
    assertEquals(
      answer.of(200, """{"b":[],"a":{"z":1,"y":{}},"c":["Ḫattuša"]}"""),
      Vector(
        "200 {",
        """  "a" : {""",
        """    "y" : {""",
        " " * 6,
        "    },",
        """    "z" : 1""",
        "  },",
        """  "b" : [""",
        "  ],",
        """  "c" : [""",
        """    "Ḫattuša"""",
        "  ]",
        "}"
      ).mkString("\n")
    )

  test("a known uid is named, another uid, a time and a day are masked, as master's normalisation did"):
    assertEquals(
      answer.of(
        404,
        """{"at":"2026-12-05T10:15:30.123Z","on":"2026-12-05","place":"01a2440b-6554-7db1-b191-59a2ab5799f8",""" +
          """"other":"01a2440b-0000-7000-8000-000000000000"}"""
      ),
      """404 {
        |  "at" : "TS",
        |  "on" : "DAY",
        |  "other" : "UUID",
        |  "place" : "place:zq_land"
        |}""".stripMargin
    )

  test("an answer without some top-level fields is laid out again without them"):
    assertEquals(
      OracleAnswer.without(answer.of(200, """{"a":1,"b":[],"c":null}"""), Set("b", "c")),
      "200 {\n  \"a\" : 1\n}"
    )

  test("a schema listing without some tables is laid out again without them"):
    assertEquals(
      OracleAnswer.withoutTables(Set("log_events"))(
        answer.of(200, """{"tables":[{"name":"log_events"},{"name":"sources"}]}""")
      ),
      "200 {\n  \"tables\" : [\n    {\n      \"name\" : \"sources\"\n    }\n  ]\n}"
    )

  test("a text answer is normalised line by line"):
    assertEquals(answer.of(200, "took · 12 ms\nplain"), "200 took · N ms\nplain")

  test("an answer file splits into its steps, each with its answer"):
    assertEquals(
      OracleAnswer.blocks("== GET /a\n200 [\n]\n== tool b {}\nno such source\n"),
      Vector(
        OracleAnswer.Block(name = "GET /a", answer = "200 [\n]"),
        OracleAnswer.Block(name = "tool b {}", answer = "no such source")
      )
    )
