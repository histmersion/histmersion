package com.histmersion
package server

import munit.FunSuite

final class BundleImportRowsSuite extends FunSuite:
  test("a stored row's stamps, plan ids and short hex tokens read as master's normalised answer"):
    assertEquals(
      BundleImportRows.tokens("""{ "a" : "20261218T120000Z-2", "b" : "plan 0123abcd", "c" : "ab12cd34" }"""),
      """{ "a" : "STAMP", "b" : "plan PLAN", "c" : "SHORT" }"""
    )

  test("a hex token inside a longer word or hyphenated name stays as written"):
    val row = """{ "srtext" : "x-ab12cd34 ab12cd34z 0123456789" }"""
    assertEquals(BundleImportRows.tokens(row), row)
