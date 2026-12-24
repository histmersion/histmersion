package com.histmersion
package util.log

import domain.kernel.entity.IdSource
import domain.kernel.problem.Problems
import util.database.SharedState
import util.log.LogService.Event
import util.log.LogService.Event.Page
import util.storage.{Files, Location, Root}

import munit.FunSuite

import java.time.{Clock, Duration, Instant}
import java.util.concurrent.atomic.AtomicReference

import scala.caps.SharedCapability

final class LogWriterSuite extends FunSuite:
  private def filed: Query = everything(Query.Store.File)

  private def recording(queue: Recording.Queue, backlog: Recording.Backlog): Recording =
    Recording(
      dir = Root("logs"),
      retention =
        Retention(ordinary = Retention.Days(30), problems = Retention.Days(90), largest = Retention.Bytes(1000000L)),
      queue = queue,
      batch = Recording.Batch(100),
      flush = Recording.Flush(200),
      backlog = backlog,
      pruneEvery = Retention.Minutes(60),
      counted = Recording.Counted("/api/health")
    )

  private def everything: Query = everything(Query.Store.Database)

  private def everything(store: Query.Store): Query =
    Query(
      trace = None,
      label = None,
      subjects = Vector.empty,
      kind = None,
      since = None,
      until = None,
      limit = Query.Limit(1000),
      before = None,
      store = store
    )

  test("one round writes every recorded event to the journal and the table under the same id"):
    val moments = Moments(Instant.parse("2026-11-20T12:00:00Z"), seed = 1L)
    val journal = JournalFiles(Files.inMemory(Location.Logs))
    val service = LogService.InMemory(SharedState(LogService.State.empty), journal, moments, moments.ids)
    val writer = LogWriterSuite.Writer(
      service,
      journal,
      recording(queue = Recording.Queue(10), backlog = Recording.Backlog(10)),
      moments,
      moments.ids
    )
    val trace = Trace.minted(moments.ids, label = Some(Trace.Label("session-7")))
    writer.record(trace, Event.Actor.Client, Vector.empty, Moments.tool(Event.Tool("search")))
    writer.record(
      trace,
      Event.Actor.Client,
      Vector.empty,
      Event.What.ProblemRaised(Some(Event.ProblemId("p1")), Event.ProblemCase("x.Y"))
    )
    writer.round()
    val stored = service.page(everything).map(_.events)
    val written = journal.page(filed).map(_.events)
    assertEquals(stored.map(_.map(_.id).toSet), written.map(_.map(_.id).toSet))
    assertEquals(stored.map(_.size), Right(2))
    assertEquals(
      stored.map(_.flatMap(_.subjects)),
      Right(Vector(Event.Subject.Problem(Event.ProblemId("p1")))),
      "a problem with an id is named by it"
    )

  test("the writes the triggers staged and the finished minutes' tallies are drained into both stores"):
    val moments = Moments(Instant.parse("2026-11-20T12:00:30Z"), seed = 2L)
    val journal = JournalFiles(Files.inMemory(Location.Logs))
    val service = LogService.InMemory(SharedState(LogService.State.empty), journal, moments, moments.ids)
    val writer = LogWriterSuite.Writer(
      service,
      journal,
      recording(queue = Recording.Queue(10), backlog = Recording.Backlog(10)),
      moments,
      moments.ids
    )
    val staged = moments.event(
      Trace.minted(moments.ids, label = None),
      Vector.empty,
      Event.What.Written(
        table = Event.Table("sources"),
        change = Event.Change.Update,
        rows = Some(Event.Count.one),
        keys = Vector(Event.Key("smith2020"))
      )
    )
    service.staged(staged)
    service.tallied(
      Event.Tally(
        minute = Event.At.of(Moments(Instant.parse("2026-11-20T11:59:00Z"), seed = 9L)),
        table = Event.Table("agent_leases"),
        change = Event.Change.Update,
        count = Event.Count.of(4L)
      )
    )
    service.tallied(
      Event.Tally(
        minute = Event.At.of(Moments(Instant.parse("2026-11-20T12:00:00Z"), seed = 9L)),
        table = Event.Table("agent_leases"),
        change = Event.Change.Update,
        count = Event.Count.of(1L)
      )
    )
    writer.round()
    val kinds = service.page(everything).map(_.events.map(_.kind).sortBy(_.ordinal))
    assertEquals(kinds, Right(Vector(Event.Kind.Written, Event.Kind.WritesCounted)), "the open minute waits")
    assertEquals(journal.page(filed).map(_.events.size), Right(2))

  test("a full queue loses the event and says how many were lost"):
    val moments = Moments(Instant.parse("2026-11-20T12:00:00Z"), seed = 3L)
    val journal = JournalFiles(Files.inMemory(Location.Logs))
    val service = LogService.InMemory(SharedState(LogService.State.empty), journal, moments, moments.ids)
    val writer = LogWriterSuite.Writer(
      service,
      journal,
      recording(queue = Recording.Queue(2), backlog = Recording.Backlog(10)),
      moments,
      moments.ids
    )
    val trace = Trace.minted(moments.ids, label = None)
    Vector("a", "b", "c").foreach(_ =>
      writer.record(trace, Event.Actor.Client, Vector.empty, Moments.tool(Event.Tool("t")))
    )
    writer.round()
    val lost = service.page(everything).map(_.events.map(_.what).filter(_.kind == Event.Kind.Lost))
    val expected: Event.What = Event.What.Lost(Event.Count.one, Event.Loss.QueueFull)
    assertEquals(lost, Right(Vector(expected)))

  test("while the table cannot be written the journal gets everything and a bounded backlog waits for the table"):
    val moments = Moments(Instant.parse("2026-11-20T12:00:00Z"), seed = 4L)
    val journal = JournalFiles(Files.inMemory(Location.Logs))
    val working = LogService.InMemory(SharedState(LogService.State.empty), journal, moments, moments.ids)
    val down = AtomicReference(true)
    val service = LogWriterSuite.Flaky(working, down)
    val writer = LogWriterSuite.Writer(
      service,
      journal,
      recording(queue = Recording.Queue(10), backlog = Recording.Backlog(2)),
      moments,
      moments.ids
    )
    val trace = Trace.minted(moments.ids, label = None)
    Vector("a", "b", "c").foreach(_ =>
      writer.record(trace, Event.Actor.Client, Vector.empty, Moments.tool(Event.Tool("t")))
    )
    writer.round()
    assertEquals(
      journal.page(filed).map(_.events.map(_.kind).sortBy(_.ordinal)),
      Right(Vector(Event.Kind.Lost, Event.Kind.ToolCalled, Event.Kind.ToolCalled, Event.Kind.ToolCalled))
    )
    assertEquals(working.page(everything).map(_.events), Right(Vector.empty))
    down.set(false)
    writer.round()
    assertEquals(working.page(everything).map(_.events.size), Right(2), "the backlog kept the newest two")

  test("reads of counted paths are tallied per operation and reported once a minute"):
    val moments = Moments(Instant.parse("2026-11-20T12:00:00Z"), seed = 5L)
    val journal = JournalFiles(Files.inMemory(Location.Logs))
    val service = LogService.InMemory(SharedState(LogService.State.empty), journal, moments, moments.ids)
    val writer = LogWriterSuite.Writer(
      service,
      journal,
      recording(queue = Recording.Queue(10), backlog = Recording.Backlog(10)),
      moments,
      moments.ids
    )
    val health = Event.Operation("GET /api/health")
    writer.count(health, Event.Keeping.Ordinary)
    writer.count(health, Event.Keeping.Problem)
    writer.round()
    assertEquals(service.page(everything).map(_.events), Right(Vector.empty))
    moments.advance(Duration.ofMinutes(1))
    writer.round()
    assertEquals(
      service.page(everything).map(_.events.map(_.what)),
      Right(
        Vector(Event.What.RequestsCounted(operation = health, count = Event.Count.of(2L), failed = Event.Count.one))
      )
    )

object LogWriterSuite:
  final class Writer(service: LogService, journal: Event.Journal, recording: Recording, clock: Clock, ids: IdSource)
      extends SharedCapability:
    private val inbox = LogInbox(recording, clock, ids)
    private val writer = LogWriter(inbox, service, journal, recording, clock)

    def record(trace: Trace, actor: Event.Actor, subjects: Vector[Event.Subject], what: Event.What): Unit =
      inbox.record(trace, actor, subjects, what)

    def count(operation: Event.Operation, keeping: Event.Keeping): Unit = inbox.count(operation, keeping)

    def round(): Unit = writer.round()

  final class Flaky(working: LogService, down: AtomicReference[Boolean]) extends LogService:
    def page(query: Query): Either[Problems, Page] = working.page(query)
    def around(problem: Event.ProblemId, limit: Query.Limit): Either[Problems, Page] = working.around(problem, limit)
    def store(pending: Vector[Event], staged: Query.Limit): Either[Problems, Vector[Event]] =
      if down.get() then throw IllegalStateException("the database is down") else working.store(pending, staged)
    def expire(retention: Retention): Either[Problems, Event.Count] =
      if down.get() then throw IllegalStateException("the database is down") else working.expire(retention)
