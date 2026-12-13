package com.histmersion
package util.process

import munit.FunSuite

import java.time.Duration

final class RunSuite extends FunSuite:
  test("a process deadline must contain at least one millisecond"):
    assertEquals(Run.Time.from(Duration.ofSeconds(2)), Right(Run.Time(2000L)))
    assert(Run.Time.from(Duration.ZERO).isLeft)
    assert(Run.Time.from(Duration.ofNanos(1L)).isLeft)
    assert(Run.Time.from(Duration.ofSeconds(-1L)).isLeft)
