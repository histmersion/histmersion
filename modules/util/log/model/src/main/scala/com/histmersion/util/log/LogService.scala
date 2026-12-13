package com.histmersion
package util.log

import domain.kernel.database.Transactor
import domain.kernel.entity.IdSource
import domain.kernel.problem.Problems
import util.log.Log.Event
import util.log.Log.Event.Page
import util.nonempty.NonEmptyVector

import java.time.Clock
import java.util.concurrent.atomic.AtomicReference

import scala.caps.SharedCapability
import scala.util.control.NonFatal

trait LogService extends SharedCapability:
  def page(query: Query): Either[Problems, Page]
  def around(problem: Event.ProblemId, limit: Query.Limit): Either[Problems, Page]
  def store(pending: Vector[Event], staged: Query.Limit): Either[Problems, Vector[Event]]
  def expire(retention: Retention): Either[Problems, Event.Count]

object LogService:
  def apply(
      transactor: Transactor,
      repository: Event.Repository,
      journal: Event.Journal,
      clock: Clock,
      ids: IdSource
  ): LogService =
    Implementation(transactor = transactor, repository = repository, journal = journal, clock = clock, ids = ids)

  final case class State(events: Vector[Event], staged: Vector[Event], tallies: Vector[Event.Tally])

  object State:
    def empty: State = State(events = Vector.empty, staged = Vector.empty, tallies = Vector.empty)

  private def unrecorded(problem: Event.ProblemId): Problems = NonEmptyVector.one(LogProblem.Unrecorded(problem))

  private def drained(tallies: Vector[Event.Tally], ids: IdSource): Vector[Event] =
    tallies.map(tally => tally.event(id = ids.next[Event](), trace = Trace.minted(ids, label = None)))

  final private class Implementation(
      transactor: Transactor,
      repository: Event.Repository,
      journal: Event.Journal,
      clock: Clock,
      ids: IdSource
  ) extends LogService:
    def page(query: Query): Either[Problems, Page] = query.store match
      case Query.Store.File     => journal.page(query)
      case Query.Store.Database =>
        try transactor.read(repository.page(query)).map(rows => query.page(rows, Page.Origin.Database))
        catch case NonFatal(_) => journal.page(query)

    def around(problem: Event.ProblemId, limit: Query.Limit): Either[Problems, Page] =
      val subject = problem.subject
      val recorded =
        try transactor.read(repository.first(subject))
        catch case NonFatal(_) => Right(None)
      recorded
        .flatMap(found => found.fold(journal.first(subject))(event => Right(Some(event))))
        .flatMap(found => found.toRight(unrecorded(problem)))
        .flatMap(event => page(Query.ofTrace(event.trace.id, limit)))
        .map(_.oldestFirst)

    def store(pending: Vector[Event], staged: Query.Limit): Either[Problems, Vector[Event]] =
      transactor.write(
        for
          written <- repository.staged(staged)
          tallies <- repository.counted
          taken = written ++ drained(tallies, ids)
          _ <- repository.insert(pending ++ taken)
        yield taken
      )

    def expire(retention: Retention): Either[Problems, Event.Count] =
      val now = Event.At.of(clock)
      for
        pruned <- journal.prune(retention, now)
        expired <- transactor.write(
          for
            aged <- repository
              .expire(ordinary = retention.ordinaryBefore(now), problems = retention.problemsBefore(now))
            shrunk <- repository.shrink(retention.largest)
          yield aged + shrunk
        )
      yield pruned + expired

  final class InMemory(state: AtomicReference[State], journal: Event.Journal, clock: Clock, ids: IdSource)
      extends LogService:
    def staged(event: Event): Unit =
      val _ = state.updateAndGet(current =>
        State(events = current.events, staged = current.staged :+ event, tallies = current.tallies)
      )

    def tallied(tally: Event.Tally): Unit =
      val _ = state.updateAndGet(current =>
        State(events = current.events, staged = current.staged, tallies = current.tallies :+ tally)
      )

    def page(query: Query): Either[Problems, Page] = query.store match
      case Query.Store.File     => journal.page(query)
      case Query.Store.Database => Right(query.page(state.get().events, Page.Origin.Database))

    def around(problem: Event.ProblemId, limit: Query.Limit): Either[Problems, Page] =
      val subject = problem.subject
      state
        .get()
        .events
        .filter(_.subjects.contains(subject))
        .sorted(using Query.newestFirst.reverse)
        .headOption
        .fold(journal.first(subject))(event => Right(Some(event)))
        .flatMap(found => found.toRight(unrecorded(problem)))
        .flatMap(event => page(Query.ofTrace(event.trace.id, limit)))
        .map(_.oldestFirst)

    def store(pending: Vector[Event], staged: Query.Limit): Either[Problems, Vector[Event]] =
      val minute = Event.At.minuteOf(Event.At.of(clock))
      val taken = AtomicReference(Vector.empty[Event])
      val _ = state.updateAndGet { current =>
        val (written, waiting) = current.staged.splitAt(Query.Limit.rowsOf(staged))
        val (finished, open) = current.tallies.partition(_.minute.isBefore(minute))
        val drainedNow = written ++ drained(finished.sorted(using Event.Tally.ordering), ids)
        taken.set(drainedNow)
        val known = current.events.map(_.id).toSet
        val added = (pending ++ drainedNow).filterNot(event => known.contains(event.id)).distinctBy(_.id)
        State(events = current.events ++ added, staged = waiting, tallies = open)
      }
      Right(taken.get())

    def expire(retention: Retention): Either[Problems, Event.Count] =
      val now = Event.At.of(clock)
      journal.prune(retention, now).map { pruned =>
        val before = state.getAndUpdate(current =>
          State(
            events = current.events.filterNot(event => event.at.isBefore(retention.before(event.keeping, now))),
            staged = current.staged,
            tallies = current.tallies
          )
        )
        val gone = before.events.count(event => event.at.isBefore(retention.before(event.keeping, now)))
        pruned + Event.Count.of(gone.toLong)
      }
