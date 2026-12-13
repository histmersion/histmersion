package com.histmersion
package util.log.stored

import domain.kernel.entity.Id
import util.log.Trace
import util.log.LogService.Event

import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}
import java.util.UUID

final class StoredEventSuite extends FunSuite:
  private def masterLines: Vector[String] = Vector(
    """{"id":"01a20a68-abc6-7195-a4f6-93b758486fb6","at":"2026-11-23T21:56:01.606634Z","trace":"01a20a68-abc5-77ec-9ba4-617a94ad0fb3","label":null,"actor":"Client","subjects":[{"Request":{"key":"01a20a68-abc5-77ec-9ba4-617a94ad0fb3"}}],"what":{"RequestAnswered":{"operation":"/api/collections/{name}","method":"GET","status":200,"ms":0,"client":"127.0.0.1","search":null}}}""",
    """{"id":"01a21000-fcfb-77c4-ad00-67b0a0ca383b","at":"2026-11-25T00:00:29.947312Z","trace":"01a21000-f6b4-7fc9-9a29-2f72f640eb23","label":null,"actor":"Worker","subjects":[],"what":{"ProviderCalled":{"upstream":"api.crossref.org","host":"api.crossref.org","status":200,"ms":422}}}""",
    """{"id":"01a21135-8623-718b-be2e-ccfad84ea160","at":"2026-11-25T05:37:30.147789Z","trace":"01a21135-60a4-77b9-b90b-97505ccde213","label":null,"actor":"Client","subjects":[],"what":{"ProviderCalled":{"upstream":"www.scopus.com","host":"www.scopus.com","status":null,"ms":6239}}}""",
    """{"id":"01a20ada-3fa7-7f1e-a64c-0570e7d06e63","at":"2026-11-24T00:00:05.031958Z","trace":"01a20ada-3fa7-7f72-85fe-e316dd380dae","label":null,"actor":"Database","subjects":[],"what":{"Written":{"table":"agent_autopilot","change":"Update","rows":1,"keys":["true"]}}}""",
    """{"id":"01a20a68-a7d9-70f2-8df3-85c21f305430","at":"2026-11-23T21:55:00.000000Z","trace":"01a20a68-a7d9-7fe5-8304-1b74217a2fcd","label":null,"actor":"Database","subjects":[],"what":{"WritesCounted":{"table":"upstream_quota","change":"Update","count":1}}}""",
    """{"id":"01a20a69-80b9-7cd8-990c-1df4f9787829","at":"2026-11-23T21:56:56.121037Z","trace":"01a20a69-80b9-71d1-926b-5170ad560274","label":null,"actor":"Server","subjects":[],"what":{"RequestsCounted":{"operation":"GET /api/health","count":2,"failed":0}}}""",
    """{"id":"01a21527-f506-7409-8360-87e28d9eb7ef","at":"2026-11-26T00:01:09.895000Z","trace":"01a21527-f506-74ed-aa39-d21f2aa066d8","label":"session-7","actor":"Client","subjects":[{"Source":{"key":"smith2020"}},{"Job":{"key":"j1"}}],"what":{"ToolCalled":{"tool":"facets"}}}""",
    """{"id":"01a21527-f506-7409-8360-87e28d9eb7f0","at":"2026-11-26T00:01:09.895000Z","trace":"01a21527-f506-74ed-aa39-d21f2aa066d8","label":null,"actor":"Server","subjects":[{"Problem":{"key":"ab12cd34"}}],"what":{"ProblemRaised":{"id":"ab12cd34","problem":"Internal.Unexpected"}}}""",
    """{"id":"01a21527-f506-7409-8360-87e28d9eb7f1","at":"2026-11-26T00:01:09.895000Z","trace":"01a21527-f506-74ed-aa39-d21f2aa066d8","label":null,"actor":"Server","subjects":[],"what":{"Lost":{"count":3,"loss":"QueueFull"}}}"""
  )

  test("every event master's server wrote reads back, each field where master put it"):
    val read = masterLines.flatMap(StoredEvent.read)
    assertEquals(read.size, masterLines.size)
    assertEquals(
      read.map(_.kind),
      Vector(
        Event.Kind.RequestAnswered,
        Event.Kind.ProviderCalled,
        Event.Kind.ProviderCalled,
        Event.Kind.Written,
        Event.Kind.WritesCounted,
        Event.Kind.RequestsCounted,
        Event.Kind.ToolCalled,
        Event.Kind.ProblemRaised,
        Event.Kind.Lost
      )
    )
    val answered = read(0)
    assertEquals(answered.id, Id.of[Event](UUID.fromString("01a20a68-abc6-7195-a4f6-93b758486fb6")))
    assertEquals(answered.at.stamp, Event.Stamp("2026-11-23T21:56:01.606634Z"))
    assertEquals(answered.trace.label, None)
    assertEquals(answered.subjects.map(_.ref), Vector(Event.Ref("request:01a20a68-abc5-77ec-9ba4-617a94ad0fb3")))
    assertEquals(
      read(2).what,
      Event.What.ProviderCalled(
        upstream = Event.Upstream("www.scopus.com"),
        host = Event.Host("www.scopus.com"),
        status = None,
        ms = Event.Millis(6239L)
      )
    )
    assertEquals(read(6).trace.label, Some(Trace.Label("session-7")))
    assertEquals(
      read(6).subjects,
      Vector(Event.Subject.Source(Event.Key("smith2020")), Event.Subject.Job(Event.Key("j1")))
    )
    assertEquals(read(7).keeping, Event.Keeping.Problem)

  test("every case reads back as it was written"):
    val start = Instant.parse("2026-11-20T09:15:02.123456Z")
    val trace =
      Trace(id = Id.of[Trace](UUID.fromString("0193a5f2-7c1e-7b3a-9f0e-2d4c6b8a1e3f")), label = Some(Trace.Label("s")))
    val subjects = Vector(
      Event.Subject.Source(Event.Key("smith2020")),
      Event.Subject.Job(Event.Key("j1")),
      Event.Subject.AgentRun(Event.Key("r1")),
      Event.Subject.Problem(Event.ProblemId("p1")),
      Event.Subject.Request(trace.id)
    )
    StoredEventSuite.every.foreach { what =>
      val event = Event(
        id = Id.of[Event](UUID.fromString("01a1f981-4912-7849-a9dc-9b021af12285")),
        at = Event.At.of(Clock.fixed(start, ZoneOffset.UTC)),
        trace = trace,
        actor = Event.Actor.Worker,
        subjects = subjects,
        what = what
      )
      assertEquals(StoredEvent.read(StoredEvent.written(event)), Some(event))
    }

  test("an event the shape does not describe is unreadable, never guessed"):
    assertEquals(StoredEvent.read("""{"id":"x"}"""), None)
    assertEquals(StoredEvent.read(masterLines(0).replace("RequestAnswered", "Answered")), None)
    assertEquals(StoredEvent.read(masterLines(3).replace("\"Update\"", "\"Upsert\"")), None)
    assertEquals(StoredEvent.read(masterLines(5).replace("\"Server\"", "\"Robot\"")), None)
    assertEquals(StoredEvent.read("not json"), None)

  test("a write statement staged by the triggers becomes a database event naming its sources and jobs"):
    val row = StagedRow(
      seq = 1L,
      id = Id.of[Event](UUID.fromString("01a1f981-4912-7849-a9dc-9b021af12285")),
      at = Event.At.of(Clock.fixed(Instant.parse("2026-11-20T09:15:02Z"), ZoneOffset.UTC)),
      trace = Id.of[Trace](UUID.fromString("0193a5f2-7c1e-7b3a-9f0e-2d4c6b8a1e3f")),
      label = None,
      table = Event.Table("jobs"),
      op = "update",
      rows = Some(Event.Count(1L)),
      keys = Vector(Event.Key("j1")),
      citekeys = Vector(Event.Key("smith2020"))
    )
    assertEquals(
      row.event.map(_.subjects),
      Some(Vector(Event.Subject.Source(Event.Key("smith2020")), Event.Subject.Job(Event.Key("j1"))))
    )
    assertEquals(row.event.map(_.actor), Some(Event.Actor.Database))
    assertEquals(
      StagedRow
        .fromTuple(
          ((1L, row.id, row.at, row.trace), (None, Event.Table("x"), "merge", None), (Vector.empty, Vector.empty))
        )
        .event,
      None
    )

object StoredEventSuite:
  def every: Vector[Event.What] =
    Vector(
      Event.What.RequestAnswered(
        operation = Event.Operation("/api/sources"),
        method = Event.Method("GET"),
        status = Event.Status(200),
        ms = Event.Millis(12L),
        client = Some(Event.Client("127.0.0.1")),
        search = Some(Event.Search("bronze age"))
      ),
      Event.What.RequestsCounted(
        operation = Event.Operation("GET /api/health"),
        count = Event.Count(40L),
        failed = Event.Count(1L)
      ),
      Event.What.ProviderCalled(
        upstream = Event.Upstream("crossref"),
        host = Event.Host("api.crossref.org"),
        status = None,
        ms = Event.Millis(5L)
      ),
      Event.What.Written(table = Event.Table("jobs"), change = Event.Change.Truncate, rows = None, keys = Vector.empty),
      Event.What.ProblemRaised(id = None, problem = Event.ProblemCase("database.Unreadable")),
      Event.What.Lost(count = Event.Count(3L), loss = Event.Loss.DatabaseBacklog),
      Event.What.ToolCalled(Event.Tool("search")),
      Event.What
        .WritesCounted(table = Event.Table("agent_leases"), change = Event.Change.Delete, count = Event.Count(12L))
    )
