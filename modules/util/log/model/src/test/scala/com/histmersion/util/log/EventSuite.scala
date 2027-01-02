package com.histmersion
package util.log

import util.log.LogService.Event

import munit.FunSuite

import java.time.Instant

final class EventSuite extends FunSuite:
  private val events = Events(Instant.parse("2026-11-20T09:15:02.123456789Z"), seed = 1L)

  test("every case names its own kind, and the kinds are the nine the filter knows"):
    assertEquals(Events.every.map(_.kind), Event.Kind.values.toVector)

  test("failures are kept as long as problems: a 5xx answer, an unreachable provider, a problem, a loss"):
    assertEquals(
      Events.every.map(_.keeping),
      Vector(
        Event.Keeping.Ordinary,
        Event.Keeping.Ordinary,
        Event.Keeping.Problem,
        Event.Keeping.Ordinary,
        Event.Keeping.Problem,
        Event.Keeping.Problem,
        Event.Keeping.Ordinary,
        Event.Keeping.Ordinary,
        Event.Keeping.Ordinary
      )
    )
    assertEquals(Events.answered(Event.Status(503)).keeping, Event.Keeping.Problem)
    assertEquals(Events.answered(Event.Status(499)).keeping, Event.Keeping.Ordinary)

  test("a moment is kept to the microsecond, as the table keeps it, and stamped with six digits"):
    val at = events.at(0L)
    assertEquals(at.stamp, Event.Stamp("2026-11-20T09:15:02.123456Z"))
    assertEquals(at.day, Event.Day("2026-11-20"))

  test("a subject's reference is what the table's subjects column holds"):
    assertEquals(Event.Subject.Source(Event.Key("smith2020")).ref, Event.Ref("source:smith2020"))
    assertEquals(Event.Subject.Job(Event.Key("j1")).ref, Event.Ref("job:j1"))
    assertEquals(Event.Subject.AgentRun(Event.Key("r1")).ref, Event.Ref("run:r1"))
    assertEquals(Event.ProblemId("ab12").subject.ref, Event.Ref("problem:ab12"))

  test("blank keys, labels and searches are none; a label and a search are cut to their longest"):
    assertEquals(Event.Key("  ").present, None)
    assertEquals(Event.Key(" j1 ").present, Some(Event.Key("j1")))
    assertEquals(Trace.Label(" session-7 ").present, Some(Trace.Label("session-7")))
    assertEquals(Trace.Label(" ").present, None)
    assertEquals(Event.Search("  ").present, None)

  test("an operation is named with its method; a method reads or writes"):
    assertEquals(Event.Operation("/api/health").by(Event.Method("GET")), Event.Operation("GET /api/health"))
    assertEquals(Event.Method("HEAD").reading, Event.Reading.Reads)
    assertEquals(Event.Method("POST").reading, Event.Reading.Writes)

  test("a minute's tally becomes one database event at the minute, with the trace it is given"):
    val trace = events.trace(None)
    val tally = Event.Tally(
      minute = events.at(0L),
      table = Event.Table("agent_leases"),
      change = Event.Change.Update,
      count = Event.Count(3L)
    )
    val id = events.ids.next[Event]()
    val made = tally.event(id = id, trace = trace)
    assertEquals(made.at, tally.minute)
    assertEquals(made.actor, Event.Actor.Database)
    assertEquals(made.what, Event.What.WritesCounted(tally.table, tally.change, tally.count))

  test("the journal's file names carry the keeping and the day, and nothing else is a journal file"):
    val name = Event.Journal.Name.of(Event.Keeping.Problem, Event.Day("2026-11-20"))
    assertEquals(name, Event.Journal.Name("problems-2026-11-20.jsonl"))
    assertEquals(name.day, Some(Event.Day("2026-11-20")))
    assertEquals(name.keeping, Event.Keeping.Problem)
    assertEquals(Event.Journal.Name("events-2026-11-20.jsonl").keeping, Event.Keeping.Ordinary)
    assertEquals(Event.Journal.Name("events-latest.jsonl").day, None)
    assertEquals(Event.Journal.Name("notes-2026-11-20.jsonl").day, None)
    assertEquals(Event.Journal.Name("events-2026-11-20.txt").day, None)
