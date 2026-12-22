package com.histmersion
package util.plugins.guard

import plugin.api.Pacing

import munit.FunSuite

import java.time.{Clock, Duration, Instant, ZoneOffset}

final class HostPacingSuite extends FunSuite:
  private val ten = Pacing.Interval(10000L)

  test("the first request to a key goes at once; the next waits the rest of the interval"):
    val clock = HostPacing.Virtual(0L)
    val pacing = HostPacing(clock)
    assertEquals(pacing.await(Pacing.Key("a.example"), ten), Pacing.Waited(0L))
    assertEquals(pacing.await(Pacing.Key("a.example"), ten), Pacing.Waited(10000L))
    assertEquals(pacing.await(Pacing.Key("a.example"), ten), Pacing.Waited(10000L))
    assertEquals(clock.waits, Vector(Duration.ofSeconds(10L), Duration.ofSeconds(10L)))
    assertEquals(clock.now, 20000L)

  test("another key is never held up, and time that passed counts towards the interval"):
    val clock = HostPacing.Virtual(0L)
    val pacing = HostPacing(clock)
    assertEquals(pacing.await(Pacing.Key("a.example"), ten), Pacing.Waited(0L))
    assertEquals(pacing.await(Pacing.Key("b.example"), ten), Pacing.Waited(0L))
    clock.waitFor(4000L)
    assertEquals(pacing.await(Pacing.Key("a.example"), ten), Pacing.Waited(6000L))
    clock.waitFor(20000L)
    assertEquals(pacing.await(Pacing.Key("b.example"), ten), Pacing.Waited(0L))

  test("a zero or negative interval admits at once; reservations made before the wait queue in order"):
    val clock = HostPacing.Virtual(0L)
    val pacing = HostPacing(clock)
    assertEquals(pacing.await(Pacing.Key("a.example"), Pacing.Interval(0L)), Pacing.Waited(0L))
    assertEquals(pacing.await(Pacing.Key("a.example"), Pacing.Interval(-5L)), Pacing.Waited(0L))
    assertEquals(HostPacing.next(None, now = 5L, step = 10L), 15L)
    assertEquals(HostPacing.next(Some(30L), now = 5L, step = 10L), 40L)
    assertEquals(HostPacing.next(Some(1L), now = 5L, step = 10L), 15L)
    assertEquals(clock.waits, Vector.empty)

  test("the live clock reads the host's clock and a zero wait does not sleep"):
    val live = HostPacing.Clock.live(Clock.fixed(Instant.ofEpochMilli(1234L), ZoneOffset.UTC))
    assertEquals(live.now, 1234L)
    live.waitFor(0L)
