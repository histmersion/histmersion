package com.histmersion
package domain.automation.models

import munit.FunSuite

final class ToolLoopSystemSuite extends FunSuite:
  test("system prompt hashes match SHA-256 vectors over their exact UTF-8 bytes"):
    assertEquals(
      ToolLoop.System.hash(ToolLoop.System("")),
      ToolLoop.System.Hash("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855")
    )
    assertEquals(
      ToolLoop.System.hash(ToolLoop.System("abc")),
      ToolLoop.System.Hash("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad")
    )
    assertEquals(
      ToolLoop.System.hash(ToolLoop.System("é𝄞")),
      ToolLoop.System.Hash("35ff9281a42a4aa3ec7d0f1e84e40bfaba55a2e98101ac9d4b5fdeb3efaa4932")
    )
