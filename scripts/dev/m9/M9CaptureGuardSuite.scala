package com.histmersion
package server.agents

import hearth.kindlings.jsoniterjson.Json

final class M9CaptureGuardSuite extends munit.FunSuite:
  test("capture credentials are redacted and the writer rejects an unredacted run token"):
    val token = "hmrt_" + "0123456789abcdef" * 4
    val source =
      s"HISTMERSION_RUN_TOKEN=$token api_key=fixture-value secret_key=private-value secret=private-value Bearer private-value"
    val clean = M9Capture.redact(source)
    assert(!clean.contains(token))
    assert(!clean.contains("fixture-value"))
    assert(!clean.contains("private-value"))
    assertEquals(M9Capture.safe(clean), clean)
    intercept[IllegalArgumentException](M9Capture.safe(token))
    intercept[IllegalArgumentException](M9Capture.safe("api_key=private-value"))

  test("structured fields and header pairs lose their secret values before serialization"):
    val value = Json.obj(
      "api_key" -> Json.fromString("private-value"),
      "headers" -> Json.arr(Json.arr(Json.fromString("Authorization"), Json.fromString("Bearer private-value")))
    )
    val expected = Json.obj(
      "api_key" -> Json.fromString("REDACTED"),
      "headers" -> Json.arr(Json.arr(Json.fromString("Authorization"), Json.fromString("REDACTED")))
    )
    assertEquals(M9Capture.redactJson(value), expected)

  test("caller URLs reject every option before connection"):
    M9Capture.guard("jdbc:postgresql://127.0.0.1:55473/fixture_test")
    intercept[IllegalArgumentException] {
      M9Capture.guard("jdbc:postgresql://127.0.0.1:55473/fixture_test?user=fixture")
    }

  test("driver metadata can append connection properties while the physical target is checked separately"):
    assertEquals(
      M9Capture.metadataTarget("jdbc:postgresql://127.0.0.1:55473/fixture_test?user=fixture&password=fixture"),
      "fixture_test"
    )
    for url <- List(
        "jdbc:postgresql://127.0.0.1:5432/fixture_test",
        "jdbc:postgresql://127.0.0.1:55573/fixture_test",
        "jdbc:postgresql://localhost:55473/fixture_test",
        "jdbc:postgresql://127.0.0.1:55473/histmersion",
        "jdbc:postgresql://127.0.0.1:55473/a/b_test"
      )
    do intercept[IllegalArgumentException](M9Capture.metadataTarget(url))
