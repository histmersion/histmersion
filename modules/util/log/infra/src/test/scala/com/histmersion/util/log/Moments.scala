package com.histmersion
package util.log

import domain.kernel.entity.{Id, IdSource}
import util.log.LogService.Event

import java.time.{Clock, Duration, Instant, ZoneId, ZoneOffset}
import java.util.SplittableRandom
import java.util.concurrent.atomic.AtomicReference

final class Moments(start: Instant, seed: Long) extends Clock:
  private val now = AtomicReference(start)
  private val random = SplittableRandom(seed)

  def getZone: ZoneId = ZoneOffset.UTC
  override def withZone(zone: ZoneId): Clock = this
  override def instant: Instant = now.get()

  def advance(by: Duration): Unit =
    val _ = now.updateAndGet(_.plus(by))

  val ids: IdSource = new IdSource:
    def next[E](): Id[E] = Id.v7[E](instant, Id.Random(high = random.nextLong(), low = random.nextLong()))

  def event(trace: Trace, subjects: Vector[Event.Subject], what: Event.What): Event =
    Event(
      id = ids.next[Event](),
      at = Event.At.of(this),
      trace = trace,
      actor = Event.Actor.Client,
      subjects = subjects,
      what = what
    )

object Moments:
  def tool(name: Event.Tool): Event.What = Event.What.ToolCalled(name)

  def problem: Event.What = Event.What.ProblemRaised(id = None, problem = Event.ProblemCase("database.Unreadable"))
