package com.histmersion
package cli.kernel

import munit.FunSuite

import java.time.Duration

final class TransportSuite extends FunSuite:
  test("poll retries back off exponentially to the configured cap without overflow"):
    val following = Transport.Following(
      timeout = Duration.ofHours(6),
      poll = Duration.ofSeconds(5),
      maximumBackoff = Duration.ofSeconds(30),
      attempts = 5
    )
    assertEquals((0 to 4).map(following.delay).toVector, Vector(5L, 10L, 20L, 30L, 30L).map(Duration.ofSeconds))
    val large = Transport.Following(
      timeout = Duration.ofHours(6),
      poll = Duration.ofSeconds(Long.MaxValue / 2),
      maximumBackoff = Duration.ofSeconds(Long.MaxValue),
      attempts = 5
    )
    assertEquals(large.delay(50), Duration.ofSeconds(Long.MaxValue))

  test("download refusals preserve the wire outcome and reject unreadable error bodies"):
    val found = Transport.rejected(
      404,
      """{"outcome":"NotFound","problems":[{"group":"backup","case":"Missing","text":"missing archive"}]}"""
    )
    assertEquals(found.exit, Exit.NotFound)
    assertEquals(found.reason, "missing archive")
    assertEquals(Transport.rejected(502, "not JSON").exit, Exit.Fault)
