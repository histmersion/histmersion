package com.histmersion.server.logging

import com.histmersion.domain.kernel.entity.{Id, IdSource}
import com.histmersion.util.log.{Event, JournalFiles, LogProblem, LogService, Query, Retention, Trace}
import com.histmersion.util.log.Event.Page
import com.histmersion.util.storage.{Files, Location}
import java.time.{Clock, Instant, ZoneOffset}
import java.util.SplittableRandom
import munit.FunSuite
import scala.caps.SharedCapability

abstract class LogServiceContract extends FunSuite:
  protected def withService[A](clock: Clock, ids: IdSource, journal: Event.Journal)(
      use: (LogService, LogServiceContract.Triggers) => A
  ): A

  private val start = Instant.parse("2026-11-20T12:00:00.123456Z")
  private val clock = Clock.fixed(start, ZoneOffset.UTC)

  private def ids(seed: Long): IdSource =
    val random = SplittableRandom(seed)
    new IdSource:
      def next[E](): Id[E] = Id.v7[E](start, Id.Random(high = random.nextLong(), low = random.nextLong()))

  private def at(text: String): Event.At = Event.At.of(Clock.fixed(Instant.parse(text), ZoneOffset.UTC))

  private def event(ids: IdSource, at: Event.At, trace: Trace, subjects: Vector[Event.Subject], what: Event.What) =
    Event(id = ids.next[Event](), at = at, trace = trace, actor = Event.Actor.Client, subjects = subjects, what = what)

  private def everything(limit: Query.Limit, before: Option[Query.Cursor]): Query =
    Query(
      trace = None,
      label = None,
      subjects = Vector.empty,
      kind = None,
      since = None,
      until = None,
      limit = limit,
      before = before,
      store = Query.Store.Database
    )

  private def tool: Event.What = Event.What.ToolCalled(Event.Tool("search"))

  private def raised(id: Event.ProblemId): Event.What =
    Event.What.ProblemRaised(id = Some(id), problem = Event.ProblemCase("database.Unreadable"))

  test("stored events come back newest first, ties by id, a page at a time"):
    val made = ids(1L)
    withService(clock, made, LogServiceContract.journal) { (log, _) =>
      val trace = Trace.minted(made, label = None)
      val same = at("2026-11-20T11:00:00.000001Z")
      val stored = Vector(
        event(made, at("2026-11-20T10:00:00Z"), trace, Vector.empty, tool),
        event(made, same, trace, Vector.empty, tool),
        event(made, same, trace, Vector.empty, tool),
        event(made, at("2026-11-20T11:30:00Z"), trace, Vector.empty, tool)
      )
      assertEquals(log.store(stored, Query.Limit.one), Right(Vector.empty))
      val expected = stored.sorted(using Query.newestFirst)
      val first = log.page(everything(Query.Limit.clamped(Some(Query.Limit(3))), None))
      assertEquals(first.map(_.events), Right(expected.take(3)))
      assertEquals(first.map(_.origin), Right(Page.Origin.Database))
      val next = first.toOption.flatMap(_.next)
      assertEquals(next, Some(Query.Cursor.of(expected(2))))
      val second = log.page(everything(Query.Limit.clamped(Some(Query.Limit(3))), next))
      assertEquals(second.map(_.events), Right(expected.drop(3)))
      assertEquals(second.map(_.next), Right(None))
    }

  test("each filter keeps what it names"):
    val made = ids(2L)
    withService(clock, made, LogServiceContract.journal) { (log, _) =>
      val labelled = Trace.minted(made, label = Some(Trace.Label("session-7")))
      val other = Trace.minted(made, label = None)
      val source = Event.Subject.Source(Event.Key("smith2020"))
      val job = Event.Subject.Job(Event.Key("j1"))
      val both = event(made, at("2026-11-20T10:00:00Z"), labelled, Vector(source, job), tool)
      val sourceOnly = event(made, at("2026-11-20T10:05:00Z"), other, Vector(source), raised(Event.ProblemId("p")))
      val none = event(made, at("2026-11-20T10:10:00Z"), other, Vector.empty, tool)
      assertEquals(log.store(Vector(both, sourceOnly, none), Query.Limit.one).map(_.size), Right(0))
      def kept(query: Query) = log.page(query).map(_.events)
      assertEquals(kept(Query.ofTrace(labelled.id, Query.Limit.most)), Right(Vector(both)))
      assertEquals(kept(Query.ofSubject(source, Query.Limit.most)), Right(Vector(sourceOnly, both)))
      assertEquals(
        kept(
          Query(
            trace = None,
            label = Some(Trace.Label("session-7")),
            subjects = Vector(source, job),
            kind = Some(Event.Kind.ToolCalled),
            since = Some(at("2026-11-20T10:00:00Z")),
            until = Some(at("2026-11-20T10:00:00Z")),
            limit = Query.Limit.most,
            before = None,
            store = Query.Store.Database
          )
        ),
        Right(Vector(both))
      )
      val problems = Query(
        trace = None,
        label = None,
        subjects = Vector.empty,
        kind = Some(Event.Kind.ProblemRaised),
        since = None,
        until = None,
        limit = Query.Limit.most,
        before = None,
        store = Query.Store.Database
      )
      assertEquals(kept(problems), Right(Vector(sourceOnly)))
    }

  test("a problem's id answers every step of its trace, oldest first; an id never raised is not found"):
    val made = ids(3L)
    withService(clock, made, LogServiceContract.journal) { (log, _) =>
      val trace = Trace.minted(made, label = None)
      val id = Event.ProblemId("p1")
      val asked = event(made, at("2026-11-20T10:00:00Z"), trace, Vector(trace.subject), tool)
      val failed = event(made, at("2026-11-20T10:00:01Z"), trace, Vector(id.subject), raised(id))
      val elsewhere = event(made, at("2026-11-20T10:00:02Z"), Trace.minted(made, label = None), Vector.empty, tool)
      assertEquals(log.store(Vector(asked, failed, elsewhere), Query.Limit.one).map(_.size), Right(0))
      assertEquals(log.around(id, Query.Limit.most).map(_.events), Right(Vector(asked, failed)))
      assertEquals(
        log.around(Event.ProblemId("p2"), Query.Limit.most).left.map(_.toVector),
        Left(Vector(LogProblem.Unrecorded(Event.ProblemId("p2"))))
      )
    }

  test("storing drains the staged writes and the finished minutes' tallies, and an id is stored once"):
    val made = ids(4L)
    withService(clock, made, LogServiceContract.journal) { (log, triggers) =>
      val trace = Trace.minted(made, label = Some(Trace.Label("s")))
      val staged = LogServiceContract.Staged(
        id = made.next[Event](),
        at = at("2026-11-20T11:59:59.5Z"),
        trace = trace,
        table = Event.Table("jobs"),
        change = Event.Change.Update,
        rows = Some(Event.Count.one),
        keys = Vector(Event.Key("j1")),
        citekeys = Vector(Event.Key("smith2020"))
      )
      triggers.staged(log, staged)
      val finished = Event.Tally(
        minute = at("2026-11-20T11:00:00Z"),
        table = Event.Table("agent_leases"),
        change = Event.Change.Update,
        count = Event.Count(3L)
      )
      val open = Event.Tally(
        minute = at("2999-01-01T00:00:00Z"),
        table = Event.Table("agent_leases"),
        change = Event.Change.Update,
        count = Event.Count(1L)
      )
      triggers.tallied(log, finished)
      triggers.tallied(log, open)
      val pending = event(made, at("2026-11-20T11:00:00Z"), trace, Vector.empty, tool)
      val taken = log.store(Vector(pending, pending), Query.Limit.most).getOrElse(fail("nothing stored"))
      assertEquals(taken.map(_.kind), Vector(Event.Kind.Written, Event.Kind.WritesCounted))
      assertEquals(taken.headOption, Some(staged.event))
      assertEquals(taken.lift(1).map(_.what), Some(finished.event(made.next[Event](), trace).what))
      assertEquals(taken.lift(1).map(_.at), Some(finished.minute))
      assertEquals(log.store(Vector(pending), Query.Limit.most), Right(Vector.empty), "the open minute waits")
      val all = log.page(everything(Query.Limit.most, None)).map(_.events)
      assertEquals(
        all.map(_.map(_.kind).sortBy(_.ordinal)),
        Right(Vector(Event.Kind.Written, Event.Kind.ToolCalled, Event.Kind.WritesCounted))
      )
    }

  test("expiry deletes ordinary events after their days and problems after theirs"):
    val made = ids(5L)
    withService(clock, made, LogServiceContract.journal) { (log, _) =>
      val trace = Trace.minted(made, label = None)
      val oldOrdinary = event(made, at("2026-10-01T00:00:00Z"), trace, Vector.empty, tool)
      val oldProblem = event(made, at("2026-10-01T00:00:00Z"), trace, Vector.empty, raised(Event.ProblemId("x")))
      val ancient = event(made, at("2026-07-01T00:00:00Z"), trace, Vector.empty, raised(Event.ProblemId("y")))
      val recent = event(made, at("2026-11-19T00:00:00Z"), trace, Vector.empty, tool)
      assertEquals(log.store(Vector(oldOrdinary, oldProblem, ancient, recent), Query.Limit.one).map(_.size), Right(0))
      val retention =
        Retention(ordinary = Retention.Days(30), problems = Retention.Days(90), largest = Retention.Bytes(1073741824L))
      assertEquals(log.expire(retention), Right(Event.Count(2L)))
      assertEquals(
        log.page(everything(Query.Limit.most, None)).map(_.events.map(_.id).toSet),
        Right(Set(oldProblem.id, recent.id))
      )
    }

object LogServiceContract:
  def journal: Event.Journal = JournalFiles(Files.inMemory(Location.Logs))

  final case class Staged(
      id: Id[Event],
      at: Event.At,
      trace: Trace,
      table: Event.Table,
      change: Event.Change,
      rows: Option[Event.Count],
      keys: Vector[Event.Key],
      citekeys: Vector[Event.Key]
  ):
    def event: Event =
      val jobs = if table == Event.Table("jobs") then keys.map(Event.Subject.Job(_)) else Vector.empty
      Event(
        id = id,
        at = at,
        trace = trace,
        actor = Event.Actor.Database,
        subjects = citekeys.map(Event.Subject.Source(_)) ++ jobs,
        what = Event.What.Written(table = table, change = change, rows = rows, keys = keys)
      )

  trait Triggers extends SharedCapability:
    def staged(log: LogService, write: Staged): Unit
    def tallied(log: LogService, tally: Event.Tally): Unit
