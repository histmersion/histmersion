package com.histmersion
package kernel.boundary.raster

import munit.FunSuite

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.util.zip.{CRC32, DeflaterOutputStream}

final class PngSuite extends FunSuite:
  private val budget = Raster.Budget(4096)
  private val signature: Vector[Byte] = Vector[Byte](0x89.toByte, 80, 78, 71, 13, 10, 26, 10)

  private def chunk(kind: String, data: Vector[Byte]): Vector[Byte] =
    val tag = kind.getBytes(StandardCharsets.US_ASCII).toVector
    val crc = CRC32()
    (tag ++ data).foreach(byte => crc.update(byte.toInt))
    ByteBuffer.allocate(4).putInt(data.size).array().toVector ++ tag ++ data ++
      ByteBuffer.allocate(4).putInt(crc.getValue.toInt).array().toVector

  private def header(width: Int, height: Int): Vector[Byte] =
    layout(width = width, height = height, colour = 2, depth = 8)

  private def layout(width: Int, height: Int, colour: Int, depth: Int): Vector[Byte] =
    ByteBuffer
      .allocate(13)
      .putInt(width)
      .putInt(height)
      .put(depth.toByte)
      .put(colour.toByte)
      .put(0.toByte)
      .put(0.toByte)
      .put(0.toByte)
      .array()
      .toVector

  private def deflate(bytes: Vector[Byte]): Vector[Byte] =
    val out = ByteArrayOutputStream()
    val compressor = DeflaterOutputStream(out)
    try
      bytes.foreach(byte => compressor.write(byte.toInt))
      compressor.finish()
      out.toByteArray.toVector
    finally compressor.close()

  private def png(raw: Vector[Byte], width: Int, height: Int, colour: Int): Vector[Byte] =
    signature ++ chunk("IHDR", layout(width = width, height = height, colour = colour, depth = 8)) ++ chunk(
      "IDAT",
      deflate(raw)
    ) ++
      chunk("IEND", Vector.empty)

  private def argb(image: Raster): Vector[Int] = image.pixels.map(Raster.Pixel.int)

  private val colours: Vector[Int] = Vector(0xff0a141e, 0xff28323c, 0xff46505a, 0xff646e78)
  private val rows: Vector[Vector[Int]] = Vector(
    Vector(0, 10, 20, 30, 40, 50, 60, 0, 70, 80, 90, 100, 110, 120),
    Vector(1, 10, 20, 30, 30, 30, 30, 1, 70, 80, 90, 30, 30, 30),
    Vector(2, 10, 20, 30, 40, 50, 60, 2, 60, 60, 60, 60, 60, 60),
    Vector(3, 10, 20, 30, 35, 40, 45, 3, 65, 70, 75, 45, 45, 45),
    Vector(4, 10, 20, 30, 30, 30, 30, 4, 60, 60, 60, 30, 30, 30)
  )

  rows.indices.foreach { filter =>
    test(s"decode RGB filter $filter against independently specified pixels") {
      val raw: Vector[Int] = rows(filter)
      val image = Png.decode(png(raw.map(_.toByte), width = 2, height = 2, colour = 2), budget).toOption.get
      assertEquals(Raster.Width.int(image.width), 2)
      assertEquals(Raster.Height.int(image.height), 2)
      assertEquals(argb(image), colours)
    }
  }

  test("decode RGBA, retaining alpha and transparent colour channels") {
    val image =
      Png.decode(png(Vector[Byte](0, 1, 2, 3, 4, 5, 6, 7, 0), width = 2, height = 1, colour = 6), budget).toOption.get
    assertEquals(argb(image), Vector(0x04010203, 0x00050607))
  }

  test("encode RGB with Sub rows and preserve pixels after decoding") {
    val image = Raster.from(width = 2, height = 2, colours.map(Raster.Pixel.argb), budget).toOption.get
    val encoded = Png.encode(image, Png.Compression(4))
    assertEquals(encoded(25), 2.toByte)
    assertEquals(Png.decode(encoded, budget).map(argb), Right(colours))
  }

  test("encode RGBA whenever any pixel is translucent") {
    val pixels = Vector(0xff010203, 0x40040506)
    val image = Raster.from(width = 2, height = 1, pixels.map(Raster.Pixel.argb), budget).toOption.get
    val encoded = Png.encode(image, Png.Compression(4))
    assertEquals(encoded(25), 6.toByte)
    assertEquals(Png.decode(encoded, budget).map(argb), Right(pixels))
  }

  test("multiple consecutive IDAT chunks form one bounded zlib stream") {
    val compressed = deflate(rows(0).map(_.toByte))
    val bytes = signature ++ chunk("IHDR", header(width = 2, height = 2)) ++ chunk("IDAT", compressed.take(3)) ++
      chunk("IDAT", compressed.drop(3)) ++ chunk("IEND", Vector.empty)
    assertEquals(Png.decode(bytes, budget).map(argb), Right(colours))
  }

  test("ancillary chunks are checked and do not change pixels") {
    val bytes = signature ++ chunk("IHDR", header(width = 2, height = 2)) ++ chunk("tEXt", Vector[Byte](65, 0, 66)) ++
      chunk("IDAT", deflate(rows(0).map(_.toByte))) ++ chunk("IEND", Vector.empty)
    assertEquals(Png.decode(bytes, budget).map(argb), Right(colours))
  }

  test("reject corrupt CRC before interpreting the payload") {
    val good = png(rows(0).map(_.toByte), width = 2, height = 2, colour = 2)
    val damaged = good.updated(16, (good(16) ^ 1).toByte)
    assertEquals(Png.decode(damaged, budget), Left(Raster.Problem.Checksum))
  }

  test("reject each truncated prefix without throwing") {
    val good = png(rows(0).map(_.toByte), width = 2, height = 2, colour = 2)
    good.indices.foreach(end => assert(Png.decode(good.take(end), budget).isLeft, s"prefix $end"))
  }

  test("reject dimensions outside the caller's pixel budget before allocation") {
    val huge =
      signature ++ chunk("IHDR", header(width = Int.MaxValue, height = Int.MaxValue)) ++ chunk("IEND", Vector.empty)
    assertEquals(Png.decode(huge, budget), Left(Raster.Problem.BudgetExceeded))
    assertEquals(
      Png.decode(png(rows(0).map(_.toByte), width = 2, height = 2, colour = 2), Raster.Budget(3)),
      Left(Raster.Problem.BudgetExceeded)
    )
  }

  test("reject zero dimensions and inconsistent raster construction") {
    val empty = signature ++ chunk("IHDR", header(width = 0, height = 2)) ++ chunk("IEND", Vector.empty)
    assertEquals(Png.decode(empty, budget), Left(Raster.Problem.Dimensions))
    assertEquals(Raster.from(width = 2, height = 2, Vector.empty, budget), Left(Raster.Problem.Layout))
  }

  test("reject unsupported bit depths, palettes, interlace and critical chunks") {
    Vector(
      layout(width = 2, height = 2, colour = 3, depth = 8),
      layout(width = 2, height = 2, colour = 2, depth = 16),
      header(width = 2, height = 2).updated(12, 1.toByte)
    ).foreach { shape =>
      val bytes = signature ++ chunk("IHDR", shape) ++ chunk("IEND", Vector.empty)
      assertEquals(Png.decode(bytes, budget), Left(Raster.Problem.Unsupported))
    }
    val unknown = signature ++ chunk("IHDR", header(width = 2, height = 2)) ++ chunk("ABCD", Vector.empty)
    assertEquals(Png.decode(unknown, budget), Left(Raster.Problem.Unsupported))
  }

  test("reject invalid row filters") {
    assertEquals(
      Png.decode(png(rows(0).map(_.toByte).updated(0, 5.toByte), width = 2, height = 2, colour = 2), budget),
      Left(Raster.Problem.Filter)
    )
  }

  test("reject missing, short and duplicate IHDR chunks") {
    assertEquals(Png.decode(signature ++ chunk("IEND", Vector.empty), budget), Left(Raster.Problem.Header))
    assertEquals(Png.decode(signature ++ chunk("IHDR", Vector.empty), budget), Left(Raster.Problem.Header))
    val twice =
      signature ++ chunk("IHDR", header(width = 2, height = 2)) ++ chunk("IHDR", header(width = 2, height = 2))
    assertEquals(Png.decode(twice, budget), Left(Raster.Problem.Header))
  }

  test("reject interrupted IDAT chunks, missing data and trailing bytes") {
    val compressed = deflate(rows(0).map(_.toByte))
    val split = signature ++ chunk("IHDR", header(width = 2, height = 2)) ++ chunk("IDAT", compressed.take(3)) ++
      chunk("tEXt", Vector.empty) ++ chunk("IDAT", compressed.drop(3)) ++ chunk("IEND", Vector.empty)
    assertEquals(Png.decode(split, budget), Left(Raster.Problem.Layout))
    val noData = signature ++ chunk("IHDR", header(width = 2, height = 2)) ++ chunk("IEND", Vector.empty)
    assertEquals(Png.decode(noData, budget), Left(Raster.Problem.Layout))
    assertEquals(
      Png.decode(png(rows(0).map(_.toByte), width = 2, height = 2, colour = 2) :+ 0.toByte, budget),
      Left(Raster.Problem.Trailing)
    )
  }

  test("reject corrupt, truncated, oversized and concatenated zlib streams") {
    def compressed(data: Vector[Byte]): Vector[Byte] =
      signature ++ chunk("IHDR", header(width = 2, height = 2)) ++ chunk("IDAT", data) ++ chunk("IEND", Vector.empty)
    assertEquals(Png.decode(compressed(Vector[Byte](0, 0, 0, 0)), budget), Left(Raster.Problem.Deflate))
    assertEquals(
      Png.decode(png(rows(0).dropRight(1).map(_.toByte), width = 2, height = 2, colour = 2), budget),
      Left(Raster.Problem.Truncated)
    )
    assertEquals(
      Png.decode(png(rows(0).map(_.toByte) :+ 0.toByte, width = 2, height = 2, colour = 2), budget),
      Left(Raster.Problem.Layout)
    )
    val one = deflate(rows(0).map(_.toByte))
    assertEquals(Png.decode(compressed(one ++ one), budget), Left(Raster.Problem.Trailing))
  }
