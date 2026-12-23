package com.histmersion.cli

import com.histmersion.util.storage.{Content, Files, Key, Location}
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

  test("with no token named, the owner's key beside the settings file is the key; no file, no key"):
    val seen = Files.temporary(Location.Scratch) {
      val files = summon[Files]
      val settings = files.path(Key.Root)
      val before = UserSettings.owned(settings)
      val written = files.write(Key("owner.key"), Content.utf8("\n the-owner-key \n"))
      val absent = UserSettings.owned(files.path(Key("absent")))
      (before, written, UserSettings.owned(settings), absent)
    }
    assertEquals(seen, Right((Right(None), Right(()), Right(Some("the-owner-key")), Right(None))))

  test("a token file's token is its first non-blank line, trimmed"):
    assertEquals(UserSettings.firstLine("\n  \n  secret \nsecond\n"), Some("secret"))
    assertEquals(UserSettings.firstLine(" \n\n"), None)
