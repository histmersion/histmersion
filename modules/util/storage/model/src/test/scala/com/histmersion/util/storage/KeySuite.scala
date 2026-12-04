package com.histmersion.util.storage

import munit.FunSuite

final class KeySuite extends FunSuite:
  test("joining keys skips the root on either side"):
    assertEquals(Key.Root / Key("a/b"), Key("a/b"))
    assertEquals(Key("a/b") / Key.Root, Key("a/b"))
    assertEquals(Key("a") / Key("b/c"), Key("a/b/c"))

  test("a key splits into its segments, its parent and its name"):
    val key = Key("originals/2026/report.pdf")
    assertEquals(key.segments, Vector(Key("originals"), Key("2026"), Key("report.pdf")))
    assertEquals(key.parent, Key("originals/2026"))
    assertEquals(key.name, Key("report.pdf"))
    assertEquals(Key.Root.parent, Key.Root)
    assertEquals(Key.Root.name, Key.Root)

  test("a key is relative and never climbs out of its store"):
    List("/etc/passwd", "../up", "a/../b", "a//b", "a/", "./a", "a\\b").foreach { text =>
      assert(Key.parsed(text).isLeft, text)
    }
    List("", "a", "a/b.c", ".hidden/x", "a..b").foreach(text => assert(Key.parsed(text).isRight, text))

  test("within is prefix by segment, not by text"):
    assert(Key("ab/c").within(Key("ab")))
    assert(!Key("abc").within(Key("ab")))
    assert(Key("anything").within(Key.Root))
