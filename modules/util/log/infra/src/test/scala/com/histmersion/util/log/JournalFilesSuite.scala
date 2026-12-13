package com.histmersion
package util.log

import util.log.LogService.Event
import util.log.LogService.Event.Page
import util.storage.{Content, Files, Key, Location}

import munit.FunSuite

import java.time.{Duration, Instant}

final class JournalFilesSuite extends FunSuite:
  private def everything(limit: Query.Limit, store: Query.Store): Query =
    Query(
      trace = None,
      label = None,
      subjects = Vector.empty,
      kind = None,
      since = None,
      until = None,
      limit = limit,
      before = None,
      store = store
    )

  test("events go to one file per day and keeping, and a page reads them back newest first across the days"):
    val files = Files.inMemory(Location.Logs)
    val journal = JournalFiles(files)
    val moments = Moments(Instant.parse("2026-11-19T23:59:00Z"), seed = 1L)
    val trace = Trace.minted(moments.ids, label = None)
    val first = moments.event(trace, Vector.empty, Moments.tool(Event.Tool("a")))
    moments.advance(Duration.ofMinutes(2))
    val second = moments.event(trace, Vector.empty, Moments.problem)
    val third = moments.event(trace, Vector.empty, Moments.tool(Event.Tool("b")))
    assertEquals(journal.append(Vector(first, second, third)), Right(()))
    assertEquals(
      files.list(Key.Root).map(_.map(_.name)),
      Right(Vector(Key("events-2026-11-19.jsonl"), Key("events-2026-11-20.jsonl"), Key("problems-2026-11-20.jsonl")))
    )
    val page = journal.page(everything(Query.Limit.clamped(Some(Query.Limit(2))), Query.Store.File))
    assertEquals(page.map(_.events.map(_.id).toSet), Right(Set(second.id, third.id)))
    assertEquals(page.map(_.origin), Right(Page.Origin.File))
    assertEquals(page.map(_.next.isDefined), Right(true))
    val all = journal.page(everything(Query.Limit.most, Query.Store.File))
    assertEquals(all.map(_.events.last), Right(first))

  test("the first event naming a subject is found in the oldest day that holds one"):
    val journal = JournalFiles(Files.inMemory(Location.Logs))
    val moments = Moments(Instant.parse("2026-11-19T12:00:00Z"), seed = 2L)
    val trace = Trace.minted(moments.ids, label = None)
    val subject = Event.ProblemId("p1").subject
    val early = moments.event(trace, Vector(subject), Moments.problem)
    moments.advance(Duration.ofDays(1))
    val later = moments.event(trace, Vector(subject), Moments.problem)
    assertEquals(journal.append(Vector(later, early)), Right(()))
    assertEquals(journal.first(subject), Right(Some(early)))
    assertEquals(journal.first(Event.ProblemId("p2").subject), Right(None))

  test("pruning drops the days past their keeping, then the oldest files over the size, never today's"):
    val files = Files.inMemory(Location.Logs)
    val journal = JournalFiles(files)
    val moments = Moments(Instant.parse("2026-10-01T12:00:00Z"), seed = 3L)
    val trace = Trace.minted(moments.ids, label = None)
    val old = moments.event(trace, Vector.empty, Moments.tool(Event.Tool("old")))
    val oldProblem = moments.event(trace, Vector.empty, Moments.problem)
    moments.advance(Duration.ofDays(40))
    val recent = moments.event(trace, Vector.empty, Moments.tool(Event.Tool("recent")))
    moments.advance(Duration.ofDays(1))
    val today = moments.event(trace, Vector.empty, Moments.tool(Event.Tool("today")))
    assertEquals(journal.append(Vector(old, oldProblem, recent, today)), Right(()))
    val keepAll =
      Retention(ordinary = Retention.Days(30), problems = Retention.Days(90), largest = Retention.Bytes(1000000L))
    assertEquals(journal.prune(keepAll, Event.At.of(moments)), Right(Event.Count.of(1L)))
    assertEquals(
      files.list(Key.Root).map(_.map(_.name)),
      Right(Vector(Key("events-2026-11-10.jsonl"), Key("events-2026-11-11.jsonl"), Key("problems-2026-10-01.jsonl")))
    )
    val tiny = Retention(ordinary = Retention.Days(30), problems = Retention.Days(90), largest = Retention.Bytes(1L))
    assertEquals(journal.prune(tiny, Event.At.of(moments)), Right(Event.Count.of(2L)))
    assertEquals(files.list(Key.Root).map(_.map(_.name)), Right(Vector(Key("events-2026-11-11.jsonl"))))

  test("the oldest files go first, until the rest fit"):
    val sizes = Vector(
      Event.Journal.Name("events-2026-11-01.jsonl") -> Retention.Bytes(10L),
      Event.Journal.Name("events-2026-11-02.jsonl") -> Retention.Bytes(10L),
      Event.Journal.Name("events-2026-11-03.jsonl") -> Retention.Bytes(10L)
    )
    assertEquals(
      JournalFiles.oldestOver(sizes, Retention.Bytes(15L), Event.Day("2026-11-03")),
      Vector(Event.Journal.Name("events-2026-11-01.jsonl"), Event.Journal.Name("events-2026-11-02.jsonl"))
    )
    assertEquals(JournalFiles.oldestOver(sizes, Retention.Bytes(30L), Event.Day("2026-11-03")), Vector.empty)
    assertEquals(
      JournalFiles.oldestOver(sizes, Retention.Bytes(0L), Event.Day("2026-11-03")),
      Vector(Event.Journal.Name("events-2026-11-01.jsonl"), Event.Journal.Name("events-2026-11-02.jsonl"))
    )

  test("a torn or foreign line in a file is skipped, the rest is read"):
    val files = Files.inMemory(Location.Logs)
    val journal = JournalFiles(files)
    val moments = Moments(Instant.parse("2026-11-20T12:00:00Z"), seed = 4L)
    val event = moments.event(Trace.minted(moments.ids, label = None), Vector.empty, Moments.tool(Event.Tool("a")))
    assertEquals(journal.append(Vector(event)), Right(()))
    assertEquals(
      files.append(Key("events-2026-11-20.jsonl"), Content.utf8("{\"id\":\"torn")),
      Right(())
    )
    assertEquals(journal.page(everything(Query.Limit.most, Query.Store.File)).map(_.events), Right(Vector(event)))
