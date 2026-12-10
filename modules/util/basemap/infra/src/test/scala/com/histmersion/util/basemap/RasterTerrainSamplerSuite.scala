package com.histmersion.util.basemap

import com.histmersion.kernel.boundary.raster.{Png, Raster}
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream
import munit.FunSuite

final class RasterTerrainSamplerSuite extends FunSuite:
  private def limits: TerrainSampler.Limits = TerrainSampler.Limits(
    bytes = TerrainSampler.Bytes(65536L),
    pixels = TerrainSampler.Pixels(4096),
    decoded = TerrainSampler.Decoded(8),
    rendered = TerrainSampler.Rendered(96),
    maximumDepth = TerrainSampler.Depth(6)
  )

  private def resource(name: String): Vector[Byte] =
    val input = Option(getClass.getResourceAsStream(s"/terrain/$name")).getOrElse(fail(name))
    try input.readAllBytes().toVector
    finally input.close()

  private def parent(bytes: Vector[Byte], mime: PmTiles.TileType.Mime): Basemap.TileAnswer.Found =
    Basemap.TileAnswer.Found(bytes, mime, Basemap.TileAnswer.GzipEncoded.lifted(raw = false))

  private def child(sampler: RasterTerrainSampler, input: Basemap.TileAnswer.Found): Basemap.TileAnswer.Found =
    sampler
      .descendant(input, TerrainSampler.Depth(1), PmTiles.TileColumn(1L), PmTiles.TileRow(0L))
      .getOrElse(fail("no descendant"))

  private def pixels(found: Basemap.TileAnswer.Found): Vector[Int] =
    Png.decode(found.bytes, Raster.Budget(4096)).getOrElse(fail("sampled PNG")).pixels.map(Raster.Pixel.int)

  test("PNG and lossless WebP parents resample decoded elevation across colour-channel carries"):
    val sampler = RasterTerrainSampler(limits)
    val expected = Vector(0xff8000c0, 0xff8000ff, 0xff8040c0, 0xff8040ff)
    val png = child(sampler, parent(resource("parent.png"), PmTiles.TileType.Png.mime))
    val webp = child(sampler, parent(resource("parent-m6.webp"), PmTiles.TileType.Webp.mime))
    assertEquals(pixels(png), expected)
    assertEquals(pixels(webp), expected)
    assertEquals(webp.mime, PmTiles.TileType.Png.mime)
    assertEquals(Basemap.TileAnswer.GzipEncoded.rawOf(webp.gzipEncoded), false)

  test("absolute descendant coordinates share the same bounded cache entry"):
    val sampler = RasterTerrainSampler(limits)
    val input = parent(resource("parent.png"), PmTiles.TileType.Png.mime)
    val first = child(sampler, input)
    val next = sampler
      .descendant(input, TerrainSampler.Depth(1), PmTiles.TileColumn(3L), PmTiles.TileRow(2L))
      .getOrElse(fail("no repeated descendant"))
    assertEquals(next.bytes, first.bytes)
    assertEquals(sampler.footprint, RasterTerrainSampler.Footprint(decoded = 1, rendered = 1))

  test("changed parent bytes invalidate both decoded and rendered cache entries"):
    val sampler = RasterTerrainSampler(
      TerrainSampler.Limits(
        bytes = limits.bytes,
        pixels = limits.pixels,
        decoded = TerrainSampler.Decoded(1),
        rendered = TerrainSampler.Rendered(1),
        maximumDepth = limits.maximumDepth
      )
    )
    val first = parent(resource("parent.png"), PmTiles.TileType.Png.mime)
    val _ = child(sampler, first)
    val raster = Raster
      .from(width = 2, height = 2, pixels = Vector.fill(4)(Raster.Pixel.argb(0xff900000)), budget = Raster.Budget(4096))
      .getOrElse(fail("constant raster"))
    val changed = parent(Png.encode(raster, Png.Compression(1)), PmTiles.TileType.Png.mime)
    assertEquals(pixels(child(sampler, changed)), Vector.fill(4)(0xff900000))
    assertEquals(sampler.footprint, RasterTerrainSampler.Footprint(decoded = 1, rendered = 1))
    assertEquals(pixels(child(sampler, first)), Vector(0xff8000c0, 0xff8000ff, 0xff8040c0, 0xff8040ff))

  test("zero cache limits disable retention without changing sampled pixels"):
    val sampler = RasterTerrainSampler(
      TerrainSampler.Limits(
        bytes = limits.bytes,
        pixels = limits.pixels,
        decoded = TerrainSampler.Decoded(0),
        rendered = TerrainSampler.Rendered(0),
        maximumDepth = limits.maximumDepth
      )
    )
    val result = child(sampler, parent(resource("parent.png"), PmTiles.TileType.Png.mime))
    assertEquals(pixels(result), Vector(0xff8000c0, 0xff8000ff, 0xff8040c0, 0xff8040ff))
    assertEquals(sampler.footprint, RasterTerrainSampler.Footprint(decoded = 0, rendered = 0))

  test("gzip transport is bounded and its flag is part of cache identity"):
    val output = ByteArrayOutputStream()
    val gzip = GZIPOutputStream(output)
    try resource("parent.png").foreach(byte => gzip.write(byte.toInt))
    finally gzip.close()
    val bytes = output.toByteArray.toVector
    val sampler = RasterTerrainSampler(limits)
    val wrapped =
      Basemap.TileAnswer.Found(bytes, PmTiles.TileType.Png.mime, Basemap.TileAnswer.GzipEncoded.lifted(raw = true))
    assertEquals(pixels(child(sampler, wrapped)), Vector(0xff8000c0, 0xff8000ff, 0xff8040c0, 0xff8040ff))
    assertEquals(
      sampler.descendant(
        parent(bytes, PmTiles.TileType.Png.mime),
        TerrainSampler.Depth(1),
        PmTiles.TileColumn(1L),
        PmTiles.TileRow(0L)
      ),
      None
    )

  test("unusable images, invalid coordinates and exhausted budgets yield no candidate"):
    val bytes = resource("parent.png")
    val input = parent(bytes, PmTiles.TileType.Png.mime)
    val sampler = RasterTerrainSampler(limits)
    assertEquals(sampler.descendant(input, TerrainSampler.Depth(0), PmTiles.TileColumn(0L), PmTiles.TileRow(0L)), None)
    assertEquals(sampler.descendant(input, TerrainSampler.Depth(31), PmTiles.TileColumn(0L), PmTiles.TileRow(0L)), None)
    assertEquals(sampler.descendant(input, TerrainSampler.Depth(1), PmTiles.TileColumn(-1L), PmTiles.TileRow(0L)), None)
    assertEquals(
      sampler.descendant(
        parent(Vector[Byte](1, 2, 3), PmTiles.TileType.Png.mime),
        TerrainSampler.Depth(1),
        PmTiles.TileColumn(0L),
        PmTiles.TileRow(0L)
      ),
      None
    )
    val small = RasterTerrainSampler(
      TerrainSampler.Limits(
        bytes = limits.bytes,
        pixels = TerrainSampler.Pixels(1),
        decoded = limits.decoded,
        rendered = limits.rendered,
        maximumDepth = limits.maximumDepth
      )
    )
    assertEquals(small.descendant(input, TerrainSampler.Depth(1), PmTiles.TileColumn(0L), PmTiles.TileRow(0L)), None)
    val short = RasterTerrainSampler(
      TerrainSampler.Limits(
        bytes = TerrainSampler.Bytes(1L),
        pixels = limits.pixels,
        decoded = limits.decoded,
        rendered = limits.rendered,
        maximumDepth = limits.maximumDepth
      )
    )
    assertEquals(short.descendant(input, TerrainSampler.Depth(1), PmTiles.TileColumn(0L), PmTiles.TileRow(0L)), None)
