package com.histmersion
package util.http

import munit.FunSuite

final class ByteCopySuite extends FunSuite:
  test("transport copies every byte without retaining the supplied array"):
    val source = (-128 to 127).map(_.toByte).toArray
    val copied = Pinned.buffered(source.iterator).toByteArray
    source(0) = 42
    assertEquals(copied.toVector, (-128 to 127).map(_.toByte).toVector)
    copied(1) = 43
    assertEquals(source(1), (-127).toByte)

  test("transport copies an empty input"):
    assertEquals(Pinned.buffered(Iterator.empty).toByteArray.toVector, Vector.empty[Byte])
