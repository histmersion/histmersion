package com.histmersion
package util.data.exchange

import munit.FunSuite

import java.time.Instant

final class SessionSuite extends FunSuite:
  test("session revisions preserve database precision and advance beyond equal or regressing clocks"):
    val now = Bundle.Time.at(Instant.parse("2026-12-15T12:13:14.123456789Z"))
    val truncated = Bundle.Time.at(Instant.parse("2026-12-15T12:13:14.123456Z"))
    assertEquals(Bundle.Time.advanced(now, None), truncated)
    assertEquals(
      Bundle.Time.advanced(now, Some(truncated)),
      Bundle.Time.at(Instant.parse("2026-12-15T12:13:14.123457Z"))
    )
    val future = Bundle.Time.at(Instant.parse("2026-12-16T00:00:00Z"))
    assertEquals(Bundle.Time.advanced(now, Some(future)), Bundle.Time.at(Instant.parse("2026-12-16T00:00:00.000001Z")))

  test("a session change requires the exact current revision"):
    val bundle = Bundle.Digest("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa")
    val now = Bundle.Time.at(Instant.parse("2026-12-15T00:00:00Z"))
    val absent = Session.empty(bundle)
    assert(absent.changed(Session.Change(Some(now), Resolution.empty), now).isLeft)
    val saved =
      absent.changed(Session.Change(None, Resolution.empty), now).fold(problems => fail(problems.toString), identity)
    assertEquals(saved.updatedAt, Some(now))
    assert(saved.changed(Session.Change(None, Resolution.empty), now).isLeft)
    assert(saved.changed(Session.Change(saved.updatedAt, Resolution.empty), now).isRight)
