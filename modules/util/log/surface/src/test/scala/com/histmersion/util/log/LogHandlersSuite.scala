package com.histmersion
package util.log

import api.log.{LogEvent, LogOperations, LogPage}
import domain.kernel.entity.{Id, IdSource}
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import kernel.boundary.text.Show.shown
import operations.grant.{Authorizer, Grant}
import util.database.SharedState
import util.log.LogService.Event
import util.log.LogService.Event.Page

import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}
import java.util.SplittableRandom

final class LogHandlersSuite extends FunSuite:
  private val clock = Clock.fixed(Instant.parse("2026-11-20T12:00:00.123456Z"), ZoneOffset.UTC)
  private val random = SplittableRandom(7L)
  private val ids: IdSource = new IdSource:
    def next[E](): Id[E] = Id.v7[E](clock.instant(), Id.Random(high = random.nextLong(), low = random.nextLong()))

  private def nothingAsked: LogPage.Asked =
    LogPage.Asked(
      trace = None,
      label = None,
      job = None,
      run = None,
      source = None,
      problem = None,
      kind = None,
      since = None,
      until = None,
      limit = None,
      before = None,
      from = None
    )

  private def emptyJournal: Event.Journal = new Event.Journal:
    def append(events: Vector[Event]): Either[Problems, Unit] = Right(())
    def page(query: Query): Either[Problems, Page] = Right(query.page(Vector.empty, Page.Origin.File))
    def first(subject: Event.Subject): Either[Problems, Option[Event]] = Right(None)
    def prune(retention: Retention, now: Event.At): Either[Problems, Event.Count] = Right(Event.Count.zero)

  private def owner(granted: Set[Grant.Name]): Authorizer =
    Authorizer(new Authorizer.Policy:
      def permits(principal: Principal): Set[Grant.Name] = granted)

  private def seeded: (LogService.InMemory, Event) =
    val service = LogService.InMemory(SharedState(LogService.State.empty), emptyJournal, clock, ids)
    val trace = Trace.minted(ids, label = Some(Trace.Label("session-7")))
    val raised = Event(
      id = ids.next[Event](),
      at = Event.At.of(clock),
      trace = trace,
      actor = Event.Actor.Server,
      subjects = Vector(Event.ProblemId("p1").subject),
      what = Event.What.ProblemRaised(id = Some(Event.ProblemId("p1")), problem = Event.ProblemCase("x.Y"))
    )
    val _ = service.store(Vector(raised), Query.Limit.one)
    (service, raised)

  test("the log is read only with settings.read, and answers its events on the wire"):
    val (service, raised) = seeded
    val controllers =
      LogControllers(service, clock, Query.Limits(standard = Query.Limit(100), most = Query.Limit(1000)))
    val refused = LogHandlers(controllers, owner(Set(Grant.InstanceRead.name)))
    assert(refused.answer(LogOperations.Events, nothingAsked, Principal.Local).isLeft)
    val handlers = LogHandlers(controllers, owner(Set(Grant.SettingsRead.name)))
    val page = handlers.answer(LogOperations.Events, nothingAsked, Principal.Local).getOrElse(fail("no page"))
    assertEquals(page.events.map(_.id.shown), Vector(raised.id.shown))
    assertEquals(page.events.map(_.at), Vector(LogEvent.At("2026-11-20T12:00:00.123456Z")))
    assertEquals(page.events.map(_.label), Vector(Some(LogEvent.Label("session-7"))))
    assertEquals(page.origin, LogPage.Origin.Database)

  test("a problem's id alone answers every step of its trace, oldest first; an unknown one is not found"):
    val (service, raised) = seeded
    val handlers = LogHandlers(
      LogControllers(service, clock, Query.Limits(standard = Query.Limit(100), most = Query.Limit(1000))),
      owner(Set(Grant.SettingsRead.name))
    )
    val asked = LogPage.Asked(
      trace = None,
      label = None,
      job = None,
      run = None,
      source = None,
      problem = Some(LogEvent.ProblemId("p1")),
      kind = None,
      since = None,
      until = None,
      limit = None,
      before = None,
      from = None
    )
    val around = handlers.answer(LogOperations.Events, asked, Principal.Local).map(_.events.map(_.trace.shown))
    assertEquals(around, Right(Vector(raised.trace.id.shown)))
    assertEquals(
      handlers.answer(LogOperations.AroundProblem, LogEvent.ProblemId("p1"), Principal.Local).map(_.events.size),
      Right(1)
    )
    val missing = handlers.answer(LogOperations.AroundProblem, LogEvent.ProblemId("nope"), Principal.Local)
    assertEquals(missing.left.map(_.toVector), Left(Vector(LogProblem.Unrecorded(Event.ProblemId("nope")))))

  test("a filter that cannot be read is refused, naming what"):
    val (service, _) = seeded
    val handlers = LogHandlers(
      LogControllers(service, clock, Query.Limits(standard = Query.Limit(100), most = Query.Limit(1000))),
      owner(Set(Grant.SettingsRead.name))
    )
    def asked(kind: Option[LogPage.Kind], trace: Option[LogEvent.Trace], since: Option[LogPage.Bound]): LogPage.Asked =
      LogPage.Asked(
        trace = trace,
        label = None,
        job = None,
        run = None,
        source = None,
        problem = None,
        kind = kind,
        since = since,
        until = None,
        limit = None,
        before = None,
        from = None
      )
    def refused(question: LogPage.Asked) =
      handlers.answer(LogOperations.Events, question, Principal.Local).left.map(_.toVector)
    assertEquals(
      refused(asked(kind = Some(LogPage.Kind("nope")), trace = None, since = None)),
      Left(Vector(LogProblem.UnknownKind(Query.KindName("nope"))))
    )
    assertEquals(
      refused(asked(kind = None, trace = Some(LogEvent.Trace("abc")), since = None)),
      Left(Vector(LogProblem.UnreadableTrace(Query.TraceText("abc"))))
    )
    assertEquals(
      refused(asked(kind = None, trace = None, since = Some(LogPage.Bound("soon")))),
      Left(Vector(LogProblem.UnreadableBound(Query.Bound("soon"))))
    )

  test("the cursor a page gives reads back as the position it names"):
    val (_, raised) = seeded
    val cursor = LogControllers.cursor(Query.Cursor.of(raised))
    assertEquals(Query.CursorText.lift.carried(cursor).read, Some(Query.Cursor.of(raised)))
