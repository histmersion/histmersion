package com.histmersion
package util.log

import domain.kernel.entity.Id
import util.log.LogService.Event
import util.log.LogService.Event.Page

import munit.FunSuite

import java.time.Instant
import java.util.UUID

final class QuerySuite extends FunSuite:
  private val events = Events(Instant.parse("2026-11-20T09:15:02Z"), seed = 2L)
  private val now = events.at(0L)

  private def everything(limit: Query.Limit): Query =
    Query(
      trace = None,
      label = None,
      subjects = Vector.empty,
      kind = None,
      since = None,
      until = None,
      limit = limit,
      before = None,
      store = Query.Store.Database
    )

  test("a page is newest first, cut to its size, with a cursor only when an older page follows"):
    val trace = events.trace(None)
    val all = Vector.tabulate(5)(second => events.event(second.toLong, trace, Vector.empty, Events.every(6)))
    val first = everything(Query.Limit(2)).page(all, Page.Origin.Database)
    assertEquals(first.events, Vector(all(4), all(3)))
    assertEquals(first.next, Some(Query.Cursor.of(all(3))))
    val second = Query(
      trace = None,
      label = None,
      subjects = Vector.empty,
      kind = None,
      since = None,
      until = None,
      limit = Query.Limit(2),
      before = first.next,
      store = Query.Store.Database
    ).page(all, Page.Origin.Database)
    assertEquals(second.events, Vector(all(2), all(1)))
    val last = everything(Query.Limit(5)).page(all, Page.Origin.File)
    assertEquals(last.next, None)
    assertEquals(last.origin, Page.Origin.File)

  test("each filter keeps only what it names: trace, label, every subject, kind and the time window"):
    val labelled = events.trace(Some(Trace.Label("session-7")))
    val other = events.trace(None)
    val source = Event.Subject.Source(Event.Key("smith2020"))
    val job = Event.Subject.Job(Event.Key("j1"))
    val both = events.event(10L, labelled, Vector(source, job), Events.every(3))
    val sourceOnly = events.event(20L, other, Vector(source), Events.every(6))
    val late = events.event(100L, other, Vector.empty, Events.every(0))
    val all = Vector(both, sourceOnly, late)
    def kept(query: Query): Vector[Event] = query.page(all, Page.Origin.Database).events
    val base = everything(Query.Limit(1000))
    assertEquals(kept(Query.ofTrace(labelled.id, Query.Limit(1000))), Vector(both))
    assertEquals(kept(Query.ofSubject(source, Query.Limit(1000))), Vector(sourceOnly, both))
    assertEquals(
      kept(
        Query(
          trace = None,
          label = Some(Trace.Label("session-7")),
          subjects = Vector(source, job),
          kind = Some(Event.Kind.Written),
          since = Some(events.at(10L)),
          until = Some(events.at(10L)),
          limit = Query.Limit(1000),
          before = None,
          store = Query.Store.Database
        )
      ),
      Vector(both)
    )
    assertEquals(kept(base).size, 3)

  test("a page's size is clamped between one and the configured most, the configured standard when not asked"):
    val limits = Query.Limits(standard = Query.Limit(100), most = Query.Limit(1000))
    assertEquals(limits.clamped(None), Query.Limit(100))
    assertEquals(limits.clamped(Some(Query.Limit(0))), Query.Limit(1))
    assertEquals(limits.clamped(Some(Query.Limit(99999))), Query.Limit(1000))
    assertEquals(limits.clamped(Some(Query.Limit(250))), Query.Limit(250))
    assertEquals(Query.Limits(standard = Query.Limit(7), most = Query.Limit(5)).clamped(None), Query.Limit(5))

  test("a cursor reads back only as the server wrote it: an instant and an id"):
    val id = Id.of[Event](UUID.fromString("01a1f981-4912-7849-a9dc-9b021af12285"))
    val written = Query.CursorText("2026-11-20T09:15:02.000000Z~01a1f981-4912-7849-a9dc-9b021af12285")
    assertEquals(written.read, Some(Query.Cursor(at = now, id = id)))
    assertEquals(Query.CursorText("garbage").read, None)
    assertEquals(Query.CursorText("not-a-time~01a1f981-4912-7849-a9dc-9b021af12285").read, None)
    assertEquals(Query.CursorText("2026-11-20T09:15:02Z~not-an-id").read, None)
    assertEquals(Query.CursorText("  ").present, None)

  test("a trace reads in any case and must be a UUID"):
    val trace = Id.of[Trace](UUID.fromString("0193a5f2-7c1e-7b3a-9f0e-2d4c6b8a1e3f"))
    assertEquals(Query.TraceText(" 0193A5F2-7C1E-7B3A-9F0E-2D4C6B8A1E3F ").read, Some(trace))
    assertEquals(Query.TraceText("abc").read, None)

  test("a kind and a store are named in any case; anything else is unknown"):
    assertEquals(Query.KindName("written").kind, Some(Event.Kind.Written))
    assertEquals(Query.KindName("nope").kind, None)
    assertEquals(Query.StoreName("FILE").store, Some(Query.Store.File))
    assertEquals(Query.StoreName("disk").store, None)

  test("a bound is a date, an instant or a span ago; a date ends at the next midnight"):
    assertEquals(
      Query.Bound("7d").read(now, Query.Edge.Start),
      Some(Event.At.lifted(Instant.parse("2026-11-13T09:15:02Z")))
    )
    assertEquals(
      Query.Bound("12h").read(now, Query.Edge.Start),
      Some(Event.At.lifted(Instant.parse("2026-11-19T21:15:02Z")))
    )
    assertEquals(
      Query.Bound("30M").read(now, Query.Edge.Start),
      Some(Event.At.lifted(Instant.parse("2026-11-20T08:45:02Z")))
    )
    assertEquals(
      Query.Bound("2026-10-01").read(now, Query.Edge.Start),
      Some(Event.At.lifted(Instant.parse("2026-10-01T00:00:00Z")))
    )
    assertEquals(
      Query.Bound("2026-10-01").read(now, Query.Edge.End),
      Some(Event.At.lifted(Instant.parse("2026-10-02T00:00:00Z")))
    )
    assertEquals(
      Query.Bound("2026-10-01T12:00:00Z").read(now, Query.Edge.End),
      Some(Event.At.lifted(Instant.parse("2026-10-01T12:00:00Z")))
    )
    assertEquals(Query.Bound("yesterday").read(now, Query.Edge.Start), None)
    assertEquals(Query.Bound("2026-13-01").read(now, Query.Edge.Start), None)

  test("only the days a window can hold are read from the journal"):
    val query = Query(
      trace = None,
      label = None,
      subjects = Vector.empty,
      kind = None,
      since = Some(Event.At.lifted(Instant.parse("2026-11-18T10:00:00Z"))),
      until = Some(Event.At.lifted(Instant.parse("2026-11-19T10:00:00Z"))),
      limit = Query.Limit(1000),
      before = None,
      store = Query.Store.File
    )
    assertEquals(
      Vector("2026-11-17", "2026-11-18", "2026-11-19", "2026-11-20").filter(day =>
        query.mayHold(Event.Day.lifted(day))
      ),
      Vector("2026-11-18", "2026-11-19")
    )
