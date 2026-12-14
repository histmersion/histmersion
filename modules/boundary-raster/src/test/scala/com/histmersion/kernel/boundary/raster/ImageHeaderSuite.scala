package com.histmersion
package kernel.boundary.raster

import kernel.boundary.raster.Image.Header

import munit.FunSuite

final class ImageHeaderSuite extends FunSuite:
  private def size(bytes: Array[Byte]): Option[(Int, Int)] =
    Header
      .measure(bytes.toVector)
      .map(header => Header.Width.int(header.width) -> Header.Height.int(header.height))

  test("measure the converter's 24-byte PNG header without decoding pixels"):
    val header = Array.fill[Byte](24)(0)
    val _ = Array[Byte](0x89.toByte, 'P', 'N', 'G', 13, 10, 26, 10).copyToArray(header)
    header(19) = 40
    header(23) = 30
    assertEquals(size(header), Some(40 -> 30))
    assertEquals(size(header.take(23)), None)

  test("preserve lenient PNG and GIF signatures and signed PNG dimensions"):
    val png = Array.fill[Byte](24)(0)
    val _ = Array[Byte](0x89.toByte, 'P', 'N', 'G').copyToArray(png)
    png(16) = 0xff.toByte
    assertEquals(size(png), Some(-16777216 -> 0))
    assertEquals(size(Array[Byte]('G', 'I', 'F', 0, 0, 0, 0, 1, 2, 0)), Some(256 -> 2))

  test("JPEG skips segments and recognizes frame markers without reading the full image"):
    val frame = Array[Byte](
      0xff.toByte,
      0xd8.toByte,
      0xff.toByte,
      0xe0.toByte,
      0,
      2,
      0xff.toByte,
      0xc2.toByte,
      0,
      8,
      8,
      0,
      30,
      0,
      40,
      0
    )
    assertEquals(size(frame), Some(40 -> 30))
    (0 until frame.length).foreach(length => assertEquals(size(frame.take(length)), None))
    frame(9) = 1
    assertEquals(size(frame), None)

  test("empty, unrelated and malformed segments have no measured dimensions"):
    assertEquals(size(Array.emptyByteArray), None)
    assertEquals(size(Array.fill[Byte](64)(0)), None)
    assertEquals(size(Array[Byte](0xff.toByte, 0xd8.toByte, 0xff.toByte, 0xe0.toByte, 0, 0, 0, 0, 0, 0, 0, 0)), None)
