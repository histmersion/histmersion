package com.histmersion.api.kernel

import munit.FunSuite

final class ApiKeySuite extends FunSuite:
  test("an entered key is trimmed, and nothing entered is no key"):
    assertEquals(ApiKey.entered("  sesame ").map(ApiKey.bearer), Some("Authorization" -> "Bearer sesame"))
    assertEquals(ApiKey.entered("   "), None)
    assertEquals(ApiKey.entered(""), None)

  test("the session is opened at the page's own path, beside the page and outside the API"):
    assertEquals(ApiKey.opening, "session")
