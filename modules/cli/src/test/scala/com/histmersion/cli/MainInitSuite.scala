package com.histmersion
package cli

class MainInitSuite extends munit.FunSuite:
  test("com.histmersion.cli.Cli initialises (no forward val references)"):
    assert(Cli.toString.nonEmpty)
