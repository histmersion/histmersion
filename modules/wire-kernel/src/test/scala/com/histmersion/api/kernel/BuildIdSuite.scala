package com.histmersion.api.kernel

import java.util.Locale
import munit.FunSuite

final class BuildIdSuite extends FunSuite:
  private def id: String = "0123456789abcdef0123456789abcdef"

  test("a build id is 32 lower-case hex digits; anything else is none"):
    assertEquals(BuildId.read(id).map(BuildId.written), Some(id))
    assertEquals(BuildId.read(id.toUpperCase(Locale.ROOT)), None)
    assertEquals(BuildId.read(id.drop(1)), None)
    assertEquals(BuildId.read("{{build}}"), None)

  test("the page and the server agree, differ, or one of them has no id"):
    val own = BuildId.read(id)
    val other = BuildId.read("f" * 32)
    assertEquals(BuildId.verdict(page = own, server = own), BuildId.Verdict.Same)
    assertEquals(BuildId.verdict(page = own, server = other), BuildId.Verdict.Updated)
    assertEquals(BuildId.verdict(page = None, server = other), BuildId.Verdict.Unknown)
    assertEquals(BuildId.verdict(page = own, server = None), BuildId.Verdict.Unknown)
