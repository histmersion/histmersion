package com.histmersion
package api.media.assets

import munit.FunSuite

import java.nio.ByteBuffer

final class BlobSuite extends FunSuite:
  private def bytes(buffer: ByteBuffer): Vector[Byte] =
    Vector.tabulate(buffer.remaining())(index => buffer.get(buffer.position() + index))

  test("received bytes snapshot the remaining range and sent buffers never expose their backing storage"):
    val input = ByteBuffer.allocate(4)
    val _ = input.put(0, 1.toByte)
    val _ = input.put(1, 2.toByte)
    val _ = input.put(2, 3.toByte)
    val _ = input.put(3, 4.toByte)
    val _ = input.position(1)
    val value = Blob.Bytes.received(input)
    val _ = input.put(1, 9.toByte)
    val first = Blob.Bytes.sent(value)
    assertEquals(bytes(first), Vector(2.toByte, 3.toByte, 4.toByte))
    val _ = first.put(0, 7.toByte)
    assertEquals(bytes(Blob.Bytes.sent(value)), Vector(2.toByte, 3.toByte, 4.toByte))

  test("empty binary values remain empty"):
    assertEquals(bytes(Blob.Bytes.sent(Blob.Bytes.received(ByteBuffer.allocate(0)))), Vector.empty)
