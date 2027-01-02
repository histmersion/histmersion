package com.histmersion
package util.log

import domain.kernel.entity.{Id, IdSource}
import util.log.LogService.Event

import java.time.{Clock, Instant, ZoneOffset}
import java.util.SplittableRandom

final class Events(start: Instant, seed: Long):
  private val random = SplittableRandom(seed)
  private val clock = Clock.fixed(start, ZoneOffset.UTC)

  val ids: IdSource = new IdSource:
    def next[E](): Id[E] = Id.v7[E](clock.instant(), Id.Random(high = random.nextLong(), low = random.nextLong()))

  def at(offsetSeconds: Long): Event.At = Event.At.of(Clock.fixed(start.plusSeconds(offsetSeconds), ZoneOffset.UTC))

  def trace(label: Option[Trace.Label]): Trace = Trace.minted(ids, label)

  def event(offsetSeconds: Long, trace: Trace, subjects: Vector[Event.Subject], what: Event.What): Event =
    Event(
      id = ids.next[Event](),
      at = at(offsetSeconds),
      trace = trace,
      actor = Event.Actor.Client,
      subjects = subjects,
      what = what
    )

object Events:
  def answered(status: Event.Status): Event.What =
    Event.What.RequestAnswered(
      operation = Event.Operation("/api/sources"),
      method = Event.Method("GET"),
      status = status,
      ms = Event.Millis(12L),
      client = Some(Event.Client("127.0.0.1")),
      search = Some(Event.Search("bronze age"))
    )

  def every: Vector[Event.What] =
    Vector(
      answered(Event.Status(200)),
      Event.What.RequestsCounted(
        operation = Event.Operation("GET /api/health"),
        count = Event.Count(40L),
        failed = Event.Count(0L)
      ),
      Event.What.ProviderCalled(
        upstream = Event.Upstream("api.crossref.org"),
        host = Event.Host("api.crossref.org"),
        status = None,
        ms = Event.Millis(5L)
      ),
      Event.What.Written(
        table = Event.Table("jobs"),
        change = Event.Change.Insert,
        rows = Some(Event.Count(2L)),
        keys = Vector(Event.Key("j1"))
      ),
      Event.What
        .ProblemRaised(id = Some(Event.ProblemId("ab12cd34")), problem = Event.ProblemCase("Internal.Unexpected")),
      Event.What.Lost(count = Event.Count(3L), loss = Event.Loss.QueueFull),
      Event.What.ToolCalled(Event.Tool("search")),
      Event.What
        .WritesCounted(table = Event.Table("agent_leases"), change = Event.Change.Update, count = Event.Count(12L)),
      Event.What.RequestAbandoned(
        operation = Event.Operation("/api/histogram"),
        method = Event.Method("GET"),
        ms = Event.Millis(840L)
      )
    )
