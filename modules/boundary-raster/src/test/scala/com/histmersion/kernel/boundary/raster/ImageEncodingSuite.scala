package com.histmersion
package kernel.boundary.raster

import munit.FunSuite

final class ImageEncodingSuite extends FunSuite:
  test("cover signatures preserve master's lenient image recognition"):
    val examples = Vector(
      Vector[Byte](0xff.toByte, 0xd8.toByte) -> Image.Encoding.Jpeg,
      Vector[Byte](0x89.toByte, 'P', 'N', 'G') -> Image.Encoding.Png,
      Vector[Byte]('G', 'I', 'F') -> Image.Encoding.Gif,
      (Vector.fill[Byte](8)(0) ++ Vector[Byte]('W', 'E', 'B', 'P')) -> Image.Encoding.Webp
    )
    examples.foreach { (bytes, expected) =>
      assertEquals(Image.Encoding.sniff(bytes), Some(expected))
      bytes.indices.foreach(length => assertEquals(Image.Encoding.sniff(bytes.take(length)), None))
    }
    assertEquals(Image.Encoding.sniff(Vector.empty), None)
    assertEquals(Image.Encoding.sniff(Vector[Byte]('s', 'v', 'g')), None)
