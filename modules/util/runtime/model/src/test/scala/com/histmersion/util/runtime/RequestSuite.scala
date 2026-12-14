package com.histmersion
package util.runtime

import munit.FunSuite

import java.io.{ByteArrayInputStream, InputStream, IOException}
import java.nio.charset.StandardCharsets.UTF_8
import java.util.concurrent.atomic.AtomicBoolean

final class RequestSuite extends FunSuite:
  test("incoming bodies lend bounded chunks and close after their consumer returns"):
    val closed = AtomicBoolean(false)
    val stream = new ByteArrayInputStream("abcde".getBytes(UTF_8)):
      override def close(): Unit = closed.set(true)
    Request.lend(stream, Response.ChunkSize(2)) { request =>
      assertEquals(request.next(), Right(Some(Vector[Byte](97, 98))))
      assertEquals(request.next(), Right(Some(Vector[Byte](99, 100))))
      assertEquals(request.next(), Right(Some(Vector[Byte](101))))
      assertEquals(request.next(), Right(None))
      assert(!closed.get())
    }
    assert(closed.get())

  test("disconnects are typed and exceptional consumers still close their body"):
    val closed = AtomicBoolean(false)
    val stream = new InputStream:
      override def read(): Int = throw IOException("fixture disconnect")
      override def close(): Unit = closed.set(true)
    val thrown = intercept[IllegalStateException] {
      Request.lend(stream, Response.ChunkSize(2)) { request =>
        assertEquals(request.next().left.map(_.head), Left(Request.Refused.Disconnected))
        throw IllegalStateException("fixture consumer failure")
      }
    }
    assertEquals(thrown.getMessage, "fixture consumer failure")
    assert(closed.get())
