package com.histmersion
package util.log

import util.log.LogService.Event
import util.storage.Root

import munit.FunSuite

import java.time.Instant

final class RetentionSuite extends FunSuite:
  private val retention =
    Retention(ordinary = Retention.Days(30), problems = Retention.Days(90), largest = Retention.Bytes(1000L))
  private val now = Event.At.lifted(Instant.parse("2026-11-20T09:15:02Z"))

  test("ordinary events are kept for their days, problems for theirs"):
    assertEquals(retention.ordinaryBefore(now), Event.At.lifted(Instant.parse("2026-10-21T09:15:02Z")))
    assertEquals(retention.problemsBefore(now), Event.At.lifted(Instant.parse("2026-08-22T09:15:02Z")))
    assertEquals(retention.before(Event.Keeping.Problem, now), retention.problemsBefore(now))

  test("the rows over the largest size go, by the table's own bytes per row, dead rows counted in the bytes"):
    def excess(bytes: Long, rows: Long, dead: Long): Event.Count =
      Retention.excess(
        Retention
          .Footprint(bytes = Retention.Bytes.of(bytes), rows = Event.Count.of(rows), dead = Event.Count.of(dead)),
        retention.largest
      )
    assertEquals(excess(bytes = 0L, rows = 0L, dead = 0L), Event.Count.zero)
    assertEquals(excess(bytes = 900L, rows = 9L, dead = 0L), Event.Count.zero)
    assertEquals(excess(bytes = 2000L, rows = 20L, dead = 0L), Event.Count.of(10L))
    assertEquals(excess(bytes = 3000L, rows = 20L, dead = 10L), Event.Count.of(10L))

  test("a read is counted only on the paths named; a write is always recorded"):
    val recording = Recording(
      dir = Root("logs"),
      retention = retention,
      queue = Recording.Queue(10),
      batch = Recording.Batch(5),
      flush = Recording.Flush(200),
      backlog = Recording.Backlog(3),
      pruneEvery = Retention.Minutes(60),
      counted = Recording.Counted("/api/health, /api/tiles/,,/web/")
    )
    val get = Event.Method("GET")
    assertEquals(recording.treatment(get, Recording.Path("/api/health")), Recording.Treatment.Counted)
    assertEquals(recording.treatment(get, Recording.Path("/api/tiles/3/4/5")), Recording.Treatment.Counted)
    assertEquals(recording.treatment(get, Recording.Path("/api/tiles")), Recording.Treatment.Counted)
    assertEquals(recording.treatment(get, Recording.Path("/api/healthy")), Recording.Treatment.Recorded)
    assertEquals(
      recording.treatment(Event.Method("POST"), Recording.Path("/api/health")),
      Recording.Treatment.Recorded
    )
    assertEquals(recording.backlog.kept(Vector(1, 2, 3, 4, 5)), (Vector(3, 4, 5), Vector(1, 2)))
    assertEquals(recording.flush.period.toMillis, 200L)
