package com.histmersion
package util.basemap

import munit.FunSuite

final class BoundedGzipSuite extends FunSuite:
  test("gzip accepts exactly the declared output bound"):
    val original = Vector.fill(64)(7.toByte)
    assertEquals(PmTiles.gunzip(PmTiles.gzip(original), PmTiles.ByteCount(64L)), Right(original))

  test("gzip refuses expansion beyond the caller's budget"):
    val compressed = PmTiles.gzip(Vector.fill(4096)(7.toByte))
    assert(PmTiles.gunzip(compressed, PmTiles.ByteCount(64L)).isLeft)

  test("a damaged header is an expected format failure"):
    assert(PmTiles.gunzip(Vector[Byte](1, 2, 3)).isLeft)

  test("empty output fits a zero bound while nonempty output does not"):
    assertEquals(PmTiles.gunzip(PmTiles.gzip(Vector.empty), PmTiles.ByteCount(0L)), Right(Vector.empty))
    assert(PmTiles.gunzip(PmTiles.gzip(Vector[Byte](1)), PmTiles.ByteCount(0L)).isLeft)
