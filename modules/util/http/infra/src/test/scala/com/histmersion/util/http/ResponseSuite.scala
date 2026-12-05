package com.histmersion.util.http

import com.histmersion.util.storage.Content
import java.io.ByteArrayInputStream
import munit.FunSuite

final class ResponseSuite extends FunSuite:
  private def answered(headers: Header*): Response = Response(Status(429), headers.toVector, Content.utf8(""))

  test("Retry-After in seconds is read whatever the header's case; a date or a negative number is not"):
    assertEquals(
      answered(Header(Header.Name("retry-after"), Header.Value.of(" 30 "))).retryAfter,
      Some(Response.Wait(30L))
    )
    assertEquals(
      answered(Header(Header.Name("Retry-After"), Header.Value.of("Wed, 21 Oct 2026 07:28:00 GMT"))).retryAfter,
      None
    )
    assertEquals(answered(Header(Header.Name("Retry-After"), Header.Value.of("-1"))).retryAfter, None)
    assertEquals(answered().retryAfter, None)

  test("a body is read up to its limit and no further; one byte more is no body"):
    def read(size: Int, limit: Response.Largest): Option[Int] =
      limit.read(ByteArrayInputStream(Array.fill[Byte](size)(7))).map(_.length)
    assertEquals(read(0, Response.Largest(0L)), Some(0))
    assertEquals(read(200000, Response.Largest(200000L)), Some(200000))
    assertEquals(read(200001, Response.Largest(200000L)), None)
    assertEquals(read(5, Response.Largest(4L)), None)
    assert(Response.Largest(4L).admits(4L))
    assert(!Response.Largest(4L).admits(5L))
