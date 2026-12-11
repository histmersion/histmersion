package com.histmersion
package util.basemap

import munit.FunSuite

final class PmTilesCoalescingSuite extends FunSuite:
  test("zero overfetch retains the original 64 KiB gap floor"):
    val first = PmTilesExtract.Chunk(PmTiles.ByteOffset(0L), PmTiles.ByteCount(100L))
    val next = PmTilesExtract.Chunk(PmTiles.ByteOffset(65636L), PmTiles.ByteCount(20L))
    assertEquals(
      PmTilesExtract.coalesce(Vector(first, next), PmTiles.ByteCount(1000000L), BasemapService.Overfetch(0.0)),
      Vector(PmTilesExtract.Chunk(PmTiles.ByteOffset(0L), PmTiles.ByteCount(65656L)))
    )
    val outside = PmTilesExtract.Chunk(PmTiles.ByteOffset(65637L), PmTiles.ByteCount(20L))
    assertEquals(
      PmTilesExtract.coalesce(Vector(first, outside), PmTiles.ByteCount(1000000L), BasemapService.Overfetch(0.0)),
      Vector(first, outside)
    )

  test("the configured fraction admits larger gaps relative to the current request"):
    val contents = Vector(
      PmTilesExtract.Chunk(PmTiles.ByteOffset(0L), PmTiles.ByteCount(200000L)),
      PmTilesExtract.Chunk(PmTiles.ByteOffset(290000L), PmTiles.ByteCount(20L))
    )
    assertEquals(
      PmTilesExtract.coalesce(contents, PmTiles.ByteCount(1000000L), BasemapService.Overfetch(0.5)),
      Vector(PmTilesExtract.Chunk(PmTiles.ByteOffset(0L), PmTiles.ByteCount(290020L)))
    )
    assertEquals(
      PmTilesExtract.coalesce(contents, PmTiles.ByteCount(1000000L), BasemapService.Overfetch(0.0)),
      contents
    )

  test("the request limit includes overfetched bytes"):
    val contents = Vector(
      PmTilesExtract.Chunk(PmTiles.ByteOffset(0L), PmTiles.ByteCount(200000L)),
      PmTilesExtract.Chunk(PmTiles.ByteOffset(290000L), PmTiles.ByteCount(20L))
    )
    assertEquals(
      PmTilesExtract.coalesce(contents, PmTiles.ByteCount(290019L), BasemapService.Overfetch(0.5)),
      contents
    )
    assertEquals(
      PmTilesExtract.coalesce(contents, PmTiles.ByteCount(290020L), BasemapService.Overfetch(0.5)),
      Vector(PmTilesExtract.Chunk(PmTiles.ByteOffset(0L), PmTiles.ByteCount(290020L)))
    )

  test("overlapping contents stay separate requests"):
    val contents = Vector(
      PmTilesExtract.Chunk(PmTiles.ByteOffset(0L), PmTiles.ByteCount(100L)),
      PmTilesExtract.Chunk(PmTiles.ByteOffset(80L), PmTiles.ByteCount(30L))
    )
    assertEquals(
      PmTilesExtract.coalesce(contents, PmTiles.ByteCount(1000000L), BasemapService.Overfetch(1.0)),
      contents
    )
