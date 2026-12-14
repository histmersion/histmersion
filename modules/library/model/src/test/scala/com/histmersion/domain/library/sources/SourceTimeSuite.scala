package com.histmersion
package domain.library.sources

import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}

final class SourceTimeSuite extends FunSuite:
  test("a source touch advances a fixed or backward clock and accepts a later clock"):
    val instant = Instant.parse("2026-01-02T03:04:05Z")
    def time(at: Instant): Source.Time = Source.Time.of(Clock.fixed(at, ZoneOffset.UTC))
    val stored = time(instant)
    val next = time(instant.plusNanos(1000L))
    assertEquals(Source.Time.advanced(stored = stored, offered = stored), next)
    assertEquals(Source.Time.advanced(stored = stored, offered = time(instant.minusSeconds(1L))), next)
    val later = time(instant.plusSeconds(1L))
    assertEquals(Source.Time.advanced(stored = stored, offered = later), later)
