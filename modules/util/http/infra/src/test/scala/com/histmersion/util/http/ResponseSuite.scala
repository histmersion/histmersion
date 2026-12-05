package com.histmersion.util.http

import com.histmersion.util.storage.Content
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
