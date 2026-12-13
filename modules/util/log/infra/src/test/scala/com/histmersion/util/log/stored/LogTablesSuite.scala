package com.histmersion
package util.log.stored

import domain.kernel.entity.Id
import util.log.Trace
import util.log.LogService.Event

import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}
import java.util.UUID

final class LogTablesSuite extends FunSuite:
  private val event = Event(
    id = Id.of[Event](UUID.fromString("01a1f981-4912-7849-a9dc-9b021af12285")),
    at = Event.At.of(Clock.fixed(Instant.parse("2026-11-20T09:15:02.123456Z"), ZoneOffset.UTC)),
    trace = Trace(id = Id.of[Trace](UUID.fromString("0193a5f2-7c1e-7b3a-9f0e-2d4c6b8a1e3f")), label = None),
    actor = Event.Actor.Server,
    subjects = Vector(Event.ProblemId("p1").subject),
    what = Event.What.ProblemRaised(id = Some(Event.ProblemId("p1")), problem = Event.ProblemCase("x.Y"))
  )

  private def row(kind: String, problem: Boolean, subjects: Vector[Event.Ref], document: String): StoredEvent.Row =
    StoredEvent.Row(
      id = event.id,
      at = event.at,
      trace = event.trace.id,
      label = event.trace.label,
      kind = kind,
      problem = problem,
      subjects = subjects,
      event = document
    )

  test("a row is read when its columns say what its event says; each column that disagrees is named"):
    val written = StoredEvent.written(event)
    val refs = event.subjects.map(_.ref)
    val rows = Vector(
      row(kind = "ProblemRaised", problem = true, subjects = refs, document = written),
      row(kind = "Written", problem = true, subjects = refs, document = written),
      row(kind = "ProblemRaised", problem = false, subjects = Vector.empty, document = written),
      row(kind = "ProblemRaised", problem = true, subjects = refs, document = "{}")
    )
    assertEquals(
      LogTables.events(rows.iterator),
      LogTables.Events(
        read = 1L,
        unreadable = Map(
          LogTables.Unread("Written", StoredEvent.Row.Column.Kind) -> 1L,
          LogTables.Unread("ProblemRaised", StoredEvent.Row.Column.Problem) -> 1L,
          LogTables.Unread("ProblemRaised", StoredEvent.Row.Column.Subjects) -> 1L,
          LogTables.Unread("ProblemRaised", StoredEvent.Row.Column.Document) -> 1L
        )
      )
    )

  test("staged writes and tallies are counted as read or unreadable"):
    assertEquals(LogTables.counted(Iterator(true, false, true)), LogTables.Rows(read = 2L, unreadable = 1L))
    assertEquals(LogTables.counted(Iterator.empty), LogTables.Rows(read = 0L, unreadable = 0L))
