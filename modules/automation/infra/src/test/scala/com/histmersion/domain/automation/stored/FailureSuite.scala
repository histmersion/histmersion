package com.histmersion
package domain.automation.stored

import domain.automation.agents.StepAttempt

import munit.FunSuite

final class FailureSuite extends FunSuite:
  test("validation words round trip through canonical problem entries"):
    val error = StepAttempt.Error("$.answer: expected \"yes\"\nAé😀")
    assertEquals(Failure.Document.read(Failure.Document.of(error)), Some(error))

  test("former problem entries retain every validation word in their stored order"):
    val document = Failure.Document(
      """[{"group":"Run","case":"Interrupted","data":{},"text":"interrupted by a restart"},{"group":"Stored","case":"Unrecognised","data":{"text":"bad answer"},"text":"bad answer"}]"""
    )
    assertEquals(Failure.Document.read(document), Some(StepAttempt.Error("interrupted by a restart\nbad answer")))

  test("an empty array, text and malformed entries are refused without fallback"):
    Vector("[]", "\"old text\"", "{}", "[{\"text\":\"only text\"}]", "null", "[").foreach { written =>
      assertEquals(Failure.Document.read(Failure.Document.parsed(written)), None)
    }
