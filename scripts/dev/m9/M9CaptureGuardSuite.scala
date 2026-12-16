package com.histmersion
package server.agents

final class M9CaptureGuardSuite extends munit.FunSuite:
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
