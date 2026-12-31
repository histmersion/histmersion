package com.histmersion
package util.jobs

import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import util.jobs.verified.Stage

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}
import java.util.UUID

final class JobQuerySuite extends FunSuite:
  private def at(text: String): Job.Time = Job.Time.of(Clock.fixed(Instant.parse(text), ZoneOffset.UTC))

  private def job(id: String, kind: Job.Kind, created: Job.Time): Job =
    Job.queued(
      id = Id.of[Job](UUID.fromString(id)),
      kind = kind,
      creator = Creator.unrecorded,
      at = created,
      detail = None,
      problems = None
    )

  private val older = job("ffffffff-0000-7000-8000-000000000000", Job.Kind("ingest"), at("2026-12-04T10:00:00Z"))
  private val tieLow = job("00000000-0000-7000-8000-000000000000", Job.Kind("ingest"), at("2026-12-04T11:00:00Z"))
  private val tieHigh = job("80000000-0000-7000-8000-000000000000", Job.Kind("reocr"), at("2026-12-04T11:00:00Z"))
  private val run = job("90000000-0000-7000-8000-000000000000", Job.Kind.agentRuns, at("2026-12-04T12:00:00Z"))

  private def query(limit: Job.Limit, before: Option[Job.Cursor]): Job.Query =
    Job.Query(kind = None, stage = None, limit = limit, before = before, since = None, until = None, subject = None)

  test("newest first orders by creation, then by UUID text, both descending"):
    assertEquals(Vector(older, tieLow, tieHigh).sorted(using Job.Query.newestFirst), Vector(tieHigh, tieLow, older))

  test("a page keeps the limit and names the last row as the cursor only when more rows follow"):
    val ordered = Vector(tieHigh, tieLow, older)
    assertEquals(
      query(Job.Limit(2), None).paged(ordered),
      Job.Page(jobs = Vector(tieHigh, tieLow), next = Some(Job.Cursor.of(tieLow)))
    )
    assertEquals(query(Job.Limit(3), None).paged(ordered), Job.Page(jobs = ordered, next = None))

  test("a cursor admits only the rows strictly older than it, the tie broken by UUID text"):
    val cursor = Some(Job.Cursor.of(tieHigh))
    assertEquals(Vector(older, tieLow, tieHigh).filter(query(Job.Limit(9), cursor).admits), Vector(older, tieLow))
    assertEquals(
      Vector(older, tieLow, tieHigh).filter(query(Job.Limit(9), Some(Job.Cursor.of(tieLow))).admits),
      Vector(older)
    )

  test("agent runs are never admitted; kind and stage narrow"):
    val open = query(Job.Limit(9), None)
    assertEquals(Vector(run, older, tieHigh).filter(open.admits), Vector(older, tieHigh))
    val ingest = open.modify(_.kind).setTo(Some(Job.Kind("ingest"))).modify(_.stage).setTo(Some(Stage.Queued))
    assertEquals(Vector(older, tieHigh).filter(ingest.admits), Vector(older))
    val done = open.modify(_.stage).setTo(Some(Stage.Done))
    assertEquals(Vector(older, tieHigh).filter(done.admits), Vector.empty)

  test("since admits from its moment on, until only before its moment"):
    val open = query(Job.Limit(9), None)
    val since = open.modify(_.since).setTo(Some(at("2026-12-04T11:00:00Z")))
    assertEquals(Vector(older, tieLow, tieHigh).filter(since.admits), Vector(tieLow, tieHigh))
    val until = open.modify(_.until).setTo(Some(at("2026-12-04T11:00:00Z")))
    assertEquals(Vector(older, tieLow, tieHigh).filter(until.admits), Vector(older))

  test("a subject matches text in the detail, ignoring case, or the start of the id"):
    val detailed = Job.queued(
      id = Id.of[Job](UUID.fromString("abcdef00-0000-7000-8000-000000000000")),
      kind = Job.Kind("ingest"),
      creator = Creator.unrecorded,
      at = at("2026-12-04T10:00:00Z"),
      detail = Some(Job.Detail("""{"citekey":"Smith_2020"}""")),
      problems = None
    )
    def about(text: String): Vector[Job] =
      val subject = Job.Subject.lift.carried(Job.Written.lifted(text))
      Vector(detailed, older).filter(query(Job.Limit(9), None).modify(_.subject).setTo(Some(subject)).admits)
    assertEquals(about("smith_2020"), Vector(detailed))
    assertEquals(about("abcdef"), Vector(detailed))
    assertEquals(about("ffffffff-0000"), Vector(older))
    assertEquals(about("cdef00"), Vector.empty)
    assertEquals(about("jones"), Vector.empty)
    assertEquals(Job.Subject("   ").present, None)
    assertEquals(Job.Subject(" smith ").present, Some(Job.Subject("smith")))

  test("a bound reads a date, an ISO instant or a span back from now; anything else is unreadable"):
    val now = at("2026-12-04T12:00:00Z")
    def read(text: String, side: Job.Bound.Side): Option[Job.Time] =
      Job.Bound.lift.carried(Job.Written.lifted(text)).at(side, now)
    assertEquals(read("2026-12-01", Job.Bound.Side.Start), Some(at("2026-12-01T00:00:00Z")))
    assertEquals(read("2026-12-01", Job.Bound.Side.End), Some(at("2026-12-02T00:00:00Z")))
    assertEquals(read("2026-12-01T08:30:00Z", Job.Bound.Side.End), Some(at("2026-12-01T08:30:00Z")))
    assertEquals(read("7d", Job.Bound.Side.Start), Some(at("2026-11-27T12:00:00Z")))
    assertEquals(read(" 12H ", Job.Bound.Side.Start), Some(at("2026-12-04T00:00:00Z")))
    assertEquals(read("30m", Job.Bound.Side.Start), Some(at("2026-12-04T11:30:00Z")))
    assertEquals(read("yesterday", Job.Bound.Side.Start), None)
    assertEquals(read("7w", Job.Bound.Side.Start), None)
    assertEquals(read("2026-13-01", Job.Bound.Side.Start), None)
    assertEquals(Job.Bound("  ").present, None)

  test("a cursor's text reads back as the cursor; anything else is unreadable"):
    val cursor = Job.Cursor.of(tieHigh)
    assertEquals(Job.CursorText.of(cursor).read, Some(cursor))
    assertEquals(Job.CursorText("2026-12-04T11:00:00Z~80000000-0000-7000-8000-000000000000").read, Some(cursor))
    assertEquals(Job.CursorText("2026-12-04T11:00:00Z").read, None)
    assertEquals(Job.CursorText("yesterday~80000000-0000-7000-8000-000000000000").read, None)
    assertEquals(Job.CursorText("2026-12-04T11:00:00Z~not-a-uuid").read, None)
    assertEquals(Job.CursorText("   ").present, None)

  test("a status names one stage, ignoring case and spaces; an unknown word names none"):
    assertEquals(Job.StatusText(" Failed ").stage, Some(Stage.Failed))
    assertEquals(Job.StatusText("cancelled").stage, Some(Stage.Cancelled))
    assertEquals(Job.StatusText("finished").stage, None)
    assertEquals(Job.StatusText("  ").present, None)

  test("the limit defaults to the configured standard and stays between 1 and the configured most"):
    val limits = Job.Limits(standard = Job.Limit(50), most = Job.Limit(500))
    assertEquals(limits.clamped(None), Job.Limit(50))
    assertEquals(limits.clamped(Some(Job.Limit(0))), Job.Limit(1))
    assertEquals(limits.clamped(Some(Job.Limit(9000))), Job.Limit(500))
    assertEquals(limits.clamped(Some(Job.Limit(20))).andOne, Job.Limit(21))
    assertEquals(Job.Limits(standard = Job.Limit(80), most = Job.Limit(30)).clamped(None), Job.Limit(30))
