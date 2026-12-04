package com.histmersion
package pluginhost

import com.histmersion.util.problem.Problem
import com.histmersion.domain.CoreQuota
import com.histmersion.domain.HttpPolicy

class MalformedUrlSuite extends munit.FunSuite:

  private val RecordIdAsPort = HttpTransport.Url("https://works.hcommons.org:29rwf-qnx05")

  test("a URL whose port is not a number is a malformed URL, not an exception (#176)"):
    val answer = SttpTransport(SttpTransport.TimeoutSeconds(5)).get(RecordIdAsPort, Map.empty)
    answer match
      case Left(Problem.Invalid.Malformed(_, _, raw, _)) =>
        assertEquals(raw, Problem.Raw("https://works.hcommons.org:29rwf-qnx05"))
      case other => fail(s"expected a malformed URL, got $other")

  test("a malformed URL is asked once, never retried (#176)"):
    val asked = java.util.concurrent.atomic.AtomicInteger(0)
    val wire = new HttpTransport:
      def get(url: HttpTransport.Url, headers: Map[CoreQuota.HeaderName, CoreQuota.HeaderValue]) =
        asked.incrementAndGet()
        Left(SttpTransport.malformed(url, "Invalid port"))
    val answer = PolicyHttp(
      HttpPolicy.UserAgent("histmersion/0.1"),
      wire,
      sleep = _ => fail("a malformed URL is never retried")
    ).bytes(RecordIdAsPort)
    assert(answer.isLeft)
    assertEquals(asked.get, 1)
