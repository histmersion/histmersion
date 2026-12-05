package com.histmersion.cli

import munit.FunSuite

final class UserSettingsSuite extends FunSuite:
  test("the variable wins over the file, which is then not read"):
    assertEquals(
      UserSettings.chosen[String](Some(" key "), Left("the file was read")),
      Right(Some("key"))
    )

  test("a blank variable falls back to the file"):
    assertEquals(UserSettings.chosen[String](Some("  "), Right(Some("from file"))), Right(Some("from file")))
    assertEquals(UserSettings.chosen[String](None, Left("unreadable")), Left("unreadable"))

  test("a token file's token is its first non-blank line, trimmed"):
    assertEquals(UserSettings.firstLine("\n  \n  secret \nsecond\n"), Some("secret"))
    assertEquals(UserSettings.firstLine(" \n\n"), None)
