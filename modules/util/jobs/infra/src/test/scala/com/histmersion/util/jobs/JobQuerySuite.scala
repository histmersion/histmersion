package com.histmersion
package util.jobs

import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import util.jobs.verified.Stage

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
    Job.Query(kind = None, stage = None, limit = limit, before = before)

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
    val ingest = Job.Query(kind = Some(Job.Kind("ingest")), stage = Some(Stage.Queued), limit = Job.Limit(9), None)
    assertEquals(Vector(older, tieHigh).filter(ingest.admits), Vector(older))
    val done = Job.Query(kind = None, stage = Some(Stage.Done), limit = Job.Limit(9), before = None)
    assertEquals(Vector(older, tieHigh).filter(done.admits), Vector.empty)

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
