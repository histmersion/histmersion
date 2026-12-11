package com.histmersion.util.basemap

import com.histmersion.util.http.{Client, Header, HttpProblem, Response, Status, Url}
import com.histmersion.util.nonempty.NonEmptyVector
import com.histmersion.util.storage.Content
import java.time.{Duration, Instant}
import munit.FunSuite

final class BasemapRetryPolicySuite extends FunSuite:
  private val now = Instant.parse("2026-12-11T00:00:00Z")
  private def response(status: Status, after: Option[Header.Value] = None): Response = Response(
    status,
    after.toVector.map(value => Header(Header.Name("Retry-After"), value)),
    Content.utf8("")
  )
  private def waitFor(answer: Response, attempt: BasemapRetry.Attempt = BasemapRetry.Attempt(0)): Option[Duration] =
    BasemapRetry.response(answer, attempt, BasemapRetry.Retries(4), now)

  test("only the original slowdown statuses are retried"):
    Vector(Status(429), Status(502), Status(503), Status(504)).foreach { code =>
      assertEquals(waitFor(response(code)), Some(Duration.ofSeconds(1L)))
    }
    Vector(Status(200), Status(404), Status(403), Status(500), Status(501)).foreach { code =>
      assertEquals(waitFor(response(code)), None)
    }

  test("backoff doubles and the configured retry count bounds the request"):
    val busy = response(Status(503))
    assertEquals(waitFor(busy), Some(Duration.ofSeconds(1L)))
    assertEquals(waitFor(busy, BasemapRetry.Attempt(1)), Some(Duration.ofSeconds(2L)))
    assertEquals(waitFor(busy, BasemapRetry.Attempt(3)), Some(Duration.ofSeconds(8L)))
    assertEquals(waitFor(busy, BasemapRetry.Attempt(4)), None)
    assertEquals(BasemapRetry.response(busy, BasemapRetry.Attempt(0), BasemapRetry.Retries(0), now), None)

  test("Retry-After seconds override backoff and negative values mean no wait"):
    assertEquals(waitFor(response(Status(429), Some(Header.Value(" 30 ")))), Some(Duration.ofSeconds(30L)))
    assertEquals(waitFor(response(Status(429), Some(Header.Value("0")))), Some(Duration.ZERO))
    assertEquals(waitFor(response(Status(429), Some(Header.Value("-1")))), Some(Duration.ZERO))

  test("Retry-After dates are relative to the injected clock"):
    assertEquals(
      waitFor(response(Status(503), Some(Header.Value("Fri, 11 Dec 2026 00:00:05 GMT")))),
      Some(Duration.ofSeconds(5L))
    )
    assertEquals(
      waitFor(response(Status(503), Some(Header.Value("Thu, 10 Dec 2026 23:59:59 GMT")))),
      Some(Duration.ZERO)
    )
    assertEquals(waitFor(response(Status(503), Some(Header.Value("not a date")))), Some(Duration.ofSeconds(1L)))

  test("a requested delay above five minutes gives up instead of shortening the provider's wait"):
    assertEquals(waitFor(response(Status(503), Some(Header.Value("300")))), Some(Duration.ofSeconds(300L)))
    assertEquals(waitFor(response(Status(503), Some(Header.Value("301")))), None)
    assertEquals(waitFor(response(Status(503), Some(Header.Value("9223372036854775807")))), None)

  test("connection failures retry but malformed, oversized and application failures do not"):
    val url = Url("https://pmtiles.test/archive.pmtiles")
    val timeout = NonEmptyVector.one(HttpProblem.TimedOut(url, Client.Seconds(1L)))
    assertEquals(
      BasemapRetry.network(timeout, BasemapRetry.Attempt(0), BasemapRetry.Retries(4)),
      Some(Duration.ofSeconds(1L))
    )
    assertEquals(BasemapRetry.network(timeout, BasemapRetry.Attempt(4), BasemapRetry.Retries(4)), None)
    Vector(
      NonEmptyVector.one(HttpProblem.Oversized(url)),
      NonEmptyVector.one(HttpProblem.Malformed(url)),
      NonEmptyVector.one(Basemap.Problem.Cancelled(Basemap.Layer.Vector.wire))
    ).foreach { problems =>
      assertEquals(BasemapRetry.network(problems, BasemapRetry.Attempt(0), BasemapRetry.Retries(4)), None)
    }
