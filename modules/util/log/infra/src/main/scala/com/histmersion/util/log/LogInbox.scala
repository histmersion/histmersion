package com.histmersion
package util.log

import domain.kernel.entity.IdSource
import util.log.LogService.Event

import java.time.Clock
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.atomic.AtomicReference

import scala.annotation.tailrec

final class LogInbox(recording: Recording, clock: Clock, ids: IdSource) extends Event.Recorder:
  private val queue = ArrayBlockingQueue[Event](Recording.Queue.capacity(recording.queue))
  private val state = AtomicReference(LogWriter.State.started(Event.At.of(clock)))

  def record(trace: Trace, actor: Event.Actor, subjects: Vector[Event.Subject], what: Event.What): Unit =
    val event = Event(
      id = ids.next[Event](),
      at = Event.At.of(clock),
      trace = trace,
      actor = actor,
      subjects = LogWriter.subjectsOf(subjects, what),
      what = what
    )
    if !queue.offer(event) then
      val _ = state.updateAndGet(_.dropped)

  def count(operation: Event.Operation, keeping: Event.Keeping): Unit =
    val _ = state.updateAndGet(_.counted(operation, keeping))

  def taken(): Vector[Event] = drained() ++ housekeeping()

  def backlog: Vector[Event] = state.get().backlog

  def backlogged(kept: Vector[Event]): Unit =
    val _ = state.updateAndGet(_.backlogged(kept))

  def pruning(now: Event.At): LogWriter.Pruning =
    val before = state.getAndUpdate(_.pruning(now, recording.pruneEvery))
    if before.pruneDue(now, recording.pruneEvery) then LogWriter.Pruning.Due else LogWriter.Pruning.NotYet

  def server(what: Event.What): Event =
    Event(
      id = ids.next[Event](),
      at = Event.At.of(clock),
      trace = Trace.minted(ids, label = None),
      actor = Event.Actor.Server,
      subjects = Vector.empty,
      what = what
    )

  private def drained(): Vector[Event] =
    @tailrec def loop(left: Int, found: Vector[Event]): Vector[Event] =
      if left <= 0 then found
      else
        Option(queue.poll()) match
          case Some(event) => loop(left - 1, found :+ event)
          case None        => found
    loop(Recording.Batch.rows(recording.batch), Vector.empty)

  private def housekeeping(): Vector[Event] =
    val now = Event.At.of(clock)
    val before = state.getAndUpdate(_.housekept(now))
    val lost = Option.when(before.lost.positive)(server(Event.What.Lost(before.lost, Event.Loss.QueueFull)))
    val counted =
      if before.due(now) then
        before.requests.toVector.sortBy((operation, _) => operation).map { (operation, tally) =>
          server(Event.What.RequestsCounted(operation = operation, count = tally._1, failed = tally._2))
        }
      else Vector.empty
    lost.toVector ++ counted
