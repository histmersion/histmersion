package com.histmersion
package util.log

import domain.kernel.database.ReadTx
import domain.kernel.entity.IdSource
import util.runtime.{Scope, Serial}

import java.time.Clock
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.atomic.AtomicReference

import scala.annotation.tailrec
import scala.caps.SharedCapability
import scala.util.NotGiven
import scala.util.control.NonFatal

final class LogWriter(
    service: LogService,
    journal: Event.Journal,
    recording: Recording,
    clock: Clock,
    ids: IdSource
) extends Event.Recorder,
      SharedCapability:
  private val queue = ArrayBlockingQueue[Event](Recording.Queue.capacity(recording.queue))
  private val serial = Serial()
  private val state = AtomicReference(LogWriter.State.started(Event.At.of(clock)))

  def record(trace: Trace, actor: Event.Actor, subjects: Vector[Event.Subject], what: Event.What): Unit =
    offer(
      Event(
        id = ids.next[Event](),
        at = Event.At.of(clock),
        trace = trace,
        actor = actor,
        subjects = LogWriter.subjectsOf(subjects, what),
        what = what
      )
    )

  def count(operation: Event.Operation, keeping: Event.Keeping): Unit =
    val _ = state.updateAndGet(_.counted(operation, keeping))

  def run()(using scope: Scope, outside: NotGiven[ReadTx]): Unit = Scope.every(recording.flush.period)(round())

  def round(): Unit = serial(written(drained() ++ housekeeping()))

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

  private def written(batch: Vector[Event]): Unit =
    val _ = journal.append(batch)
    val pending = state.get().backlog ++ batch
    val stored =
      try service.store(pending, recording.batch.limit).toOption
      catch case NonFatal(_) => None
    stored match
      case Some(taken) =>
        val _ = state.updateAndGet(_.backlogged(Vector.empty))
        val _ = journal.append(taken)
      case None =>
        val (kept, over) = recording.backlog.kept(pending)
        val _ = state.updateAndGet(_.backlogged(kept))
        if over.nonEmpty then
          val _ = journal.append(Vector(server(Event.What.Lost(Event.Count.sizeOf(over), Event.Loss.DatabaseBacklog))))
    pruned()

  private def pruned(): Unit =
    val now = Event.At.of(clock)
    val before = state.getAndUpdate(_.pruning(now, recording.pruneEvery))
    if before.pruneDue(now, recording.pruneEvery) then
      val _ =
        try service.expire(recording.retention)
        catch case NonFatal(_) => journal.prune(recording.retention, now)

  private def offer(event: Event): Unit =
    if !queue.offer(event) then
      val _ = state.updateAndGet(_.dropped)

  private def server(what: Event.What): Event =
    Event(
      id = ids.next[Event](),
      at = Event.At.of(clock),
      trace = Trace.minted(ids, label = None),
      actor = Event.Actor.Server,
      subjects = Vector.empty,
      what = what
    )

object LogWriter:
  def subjectsOf(named: Vector[Event.Subject], what: Event.What): Vector[Event.Subject] = what match
    case Event.What.ProblemRaised(Some(id), _) => (named :+ id.subject).distinct
    case Event.What.ProblemRaised(None, _)     => named
    case Event.What.RequestAnswered(_, _, _, _, _, _) | Event.What.RequestsCounted(_, _, _) |
        Event.What.ProviderCalled(_, _, _, _) | Event.What.Written(_, _, _, _) | Event.What.Lost(_, _) |
        Event.What.ToolCalled(_) | Event.What.WritesCounted(_, _, _) =>
      named

  final case class State(
      lost: Event.Count,
      requests: Map[Event.Operation, (Event.Count, Event.Count)],
      countedSince: Event.At,
      backlog: Vector[Event],
      prunedAt: Option[Event.At]
  ):
    def counted(operation: Event.Operation, keeping: Event.Keeping): State =
      val (count, failed) = requests.getOrElse(operation, (Event.Count.zero, Event.Count.zero))
      val failing = keeping match
        case Event.Keeping.Problem  => Event.Count.one
        case Event.Keeping.Ordinary => Event.Count.zero
      State(
        lost = lost,
        requests = requests.updated(operation, (count + Event.Count.one, failed + failing)),
        countedSince = countedSince,
        backlog = backlog,
        prunedAt = prunedAt
      )

    def dropped: State =
      State(
        lost = lost + Event.Count.one,
        requests = requests,
        countedSince = countedSince,
        backlog = backlog,
        prunedAt = prunedAt
      )

    private[log] def due(now: Event.At): Boolean = !countedSince.isAfter(now.minutesBefore(State.minute))

    def housekept(now: Event.At): State =
      val counting = due(now)
      State(
        lost = Event.Count.zero,
        requests = if counting then Map.empty else requests,
        countedSince = if counting then now else countedSince,
        backlog = backlog,
        prunedAt = prunedAt
      )

    def backlogged(kept: Vector[Event]): State =
      State(lost = lost, requests = requests, countedSince = countedSince, backlog = kept, prunedAt = prunedAt)

    private[log] def pruneDue(now: Event.At, every: Retention.Minutes): Boolean =
      prunedAt.forall(last => !last.isAfter(now.minutesBefore(every)))

    def pruning(now: Event.At, every: Retention.Minutes): State =
      State(
        lost = lost,
        requests = requests,
        countedSince = countedSince,
        backlog = backlog,
        prunedAt = if pruneDue(now, every) then Some(now) else prunedAt
      )

  object State:
    private[log] def minute: Retention.Minutes = Retention.Minutes(1)

    def started(now: Event.At): State =
      State(
        lost = Event.Count.zero,
        requests = Map.empty,
        countedSince = now,
        backlog = Vector.empty,
        prunedAt = None
      )
