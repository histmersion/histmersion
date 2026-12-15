package com.histmersion
package util.http

import util.storage.Content

import munit.FunSuite

final class ResponseSuite extends FunSuite:
  test("response diagnostics retain the actual status, URL and response body"):
    val answer = Response(Status(404), Vector.empty, Content.utf8("missing object"))
    assertEquals(
      answer.diagnostic(Url("https://api.zq.example/object")),
      Response.Diagnostic("api.zq.example answered HTTP 404 at https://api.zq.example/object — missing object")
    )
    assertEquals(
      answer.diagnostic(Url("malformed")),
      Response.Diagnostic("malformed answered HTTP 404 at malformed — missing object")
    )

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

  test("a limit admits a body of its size and no larger; it reads as a count a stream can take"):
    assert(Response.Largest(4L).admits(4L))
    assert(!Response.Largest(4L).admits(5L))
    assertEquals(Response.Largest(4L).bytes, 4L)
    assertEquals(Response.Largest(-3L).bytes, 0L)
    assertEquals(Response.Largest(9223372036854775807L).bytes, Int.MaxValue.toLong - 1L)
