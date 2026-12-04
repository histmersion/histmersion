package com.histmersion.util.identity

import com.histmersion.domain.kernel.entity.Id
import java.time.{Clock, Instant, ZoneOffset}
import java.util.SplittableRandom
import munit.FunSuite

final class IdsSuite extends FunSuite:
  final private class Source

  private val at = Instant.parse("2026-12-04T12:00:00.123Z")
  private def fixed(seed: Long): Ids = Ids(Clock.fixed(at, ZoneOffset.UTC), SplittableRandom(seed))

  test("an id is version 7 and carries the clock's millisecond"):
    val id = fixed(1L).next[Source]()
    assert(id.isVersion7)
    assertEquals(id.createdAt, at)

  test("ids drawn in one millisecond are distinct"):
    val ids = fixed(2L)
    val drawn = Vector.fill(10_000)(ids.next[Source]())
    assertEquals(drawn.distinct.size, drawn.size)

  test("the same clock and seed give the same ids: a test can replay them"):
    assertEquals(Vector.fill(3)(fixed(3L).next[Source]()), Vector.fill(3)(fixed(3L).next[Source]()))
    val replayed: Id[Source] = fixed(4L).next[Source]()
    assertEquals(replayed, fixed(4L).next[Source]())
