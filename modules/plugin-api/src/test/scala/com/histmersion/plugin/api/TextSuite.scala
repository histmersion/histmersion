package com.histmersion
package plugin.api

import munit.FunSuite

final class TextSuite extends FunSuite:
  test("copy immutable bytes without text decoding"):
    val source = Vector[Byte](0, 1, -1, 127, -128)
    val copied = Text.bytes(source)
    assertEquals(copied.toVector, source)
    assertEquals(Text.bytes(Vector.empty).length, 0)

  test("encode immutable UTF-8 bytes and decode bounded input"):
    val bytes = Text.utf8Bytes("λ paper")
    assertEquals(Text.utf8(bytes), "λ paper")
    assertEquals(Text.utf8(bytes, limit = 2), "λ")
    assertEquals(Text.utf8(bytes, limit = -1), "")
    assertEquals(Text.latin1(Text.utf8Bytes("paper"), limit = 3), "pap")

  test("encode form data and calculate the upstream's checksum"):
    assertEquals(Text.form("a b/c+λ"), "a+b%2Fc%2B%CE%BB")
    assertEquals(Text.md5(Text.utf8Bytes("abc")), "900150983cd24fb0d6963f7d28e17f72")

  test("decode public API URL components and refuse malformed escapes"):
    assertEquals(Text.decodeForm(Text.form("a b/c+λ")), Some("a b/c+λ"))
    assertEquals(Text.decodeForm("File%3AA%2BB.jpg"), Some("File:A+B.jpg"))
    assertEquals(Text.decodeForm("a+b"), Some("a b"))
    Vector("%", "%0", "%GG").foreach(value => assertEquals(Text.decodeForm(value), None))
