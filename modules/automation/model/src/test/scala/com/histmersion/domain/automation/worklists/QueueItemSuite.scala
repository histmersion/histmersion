package com.histmersion
package domain.automation.worklists

import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}

final class QueueItemSuite extends FunSuite:
  test("the log day is UTC for every clock zone on both sides of midnight"):
    val cases = Vector(
      "2026-12-19T23:59:59.999999Z" -> QueueItem.Topic("2026-12-19"),
      "2026-12-20T00:00:00Z" -> QueueItem.Topic("2026-12-20")
    )
    cases.foreach { (instant, expected) =>
      (-18 to 18).foreach { hours =>
        val clock = Clock.fixed(Instant.parse(instant), ZoneOffset.ofHours(hours))
        assertEquals(QueueItem.Topic.day(clock), expected)
      }
    }

  test("queue vocabulary values round-trip and open, done and prose remain distinct"):
    QueueItem.List.values.foreach(value => assertEquals(QueueItem.List.read(value.wire), Some(value)))
    QueueItem.Status.values.foreach(value => assertEquals(QueueItem.Status.read(value.wire), Some(value)))
    QueueItem.Actor.values.foreach(value => assertEquals(QueueItem.Actor.read(value.wire), Some(value)))
    assertEquals(QueueItem.Status.values.toVector.distinct.size, 3)
