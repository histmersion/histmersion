package com.histmersion
package util.log

import domain.kernel.database.Transactor
import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.entity.Id
import domain.kernel.entity.IdSource
import domain.kernel.problem.Problems
import kernel.Newtype
import util.database.SharedState
import util.log.LogService.Event
import util.log.LogService.Event.Page
import util.nonempty.NonEmptyVector

import io.github.iltotore.iron.constraint.any.Pure

import java.time.{Clock, Duration, Instant, ZoneOffset}
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.concurrent.atomic.AtomicReference

import scala.caps.SharedCapability
import scala.util.control.NonFatal

trait LogService extends SharedCapability:
  def page(query: Query): Either[Problems, Page]
  def around(problem: Event.ProblemId, limit: Query.Limit): Either[Problems, Page]
  def store(pending: Vector[Event], staged: Query.Limit): Either[Problems, Vector[Event]]
  def expire(retention: Retention): Either[Problems, Event.Count]

object LogService:
  final case class Event(
      id: Id[Event],
      at: Event.At,
      trace: Trace,
      actor: Event.Actor,
      subjects: Vector[Event.Subject],
      what: Event.What
  ) derives CanEqual:
    def kind: Event.Kind = what.kind

    def keeping: Event.Keeping = what.keeping

  object Event:
    final case class Page(events: Vector[Event], next: Option[Query.Cursor], origin: Page.Origin) derives CanEqual:
      def oldestFirst: Page = Page(events = events.reverse, next = next, origin = origin)

    object Page:
      enum Origin derives CanEqual:
        case Database, File

    trait Repository:
      def page(query: Query)(using ReadTx): Either[Problems, Vector[Event]]
      def first(subject: Subject)(using ReadTx): Either[Problems, Option[Event]]
      def insert(events: Vector[Event])(using WriteTx): Either[Problems, Count]
      def staged(limit: Query.Limit)(using WriteTx): Either[Problems, Vector[Event]]
      def counted(using WriteTx): Either[Problems, Vector[Tally]]
      def expire(ordinary: At, problems: At)(using WriteTx): Either[Problems, Count]
      def shrink(largest: Retention.Bytes)(using WriteTx): Either[Problems, Count]

    trait Journal extends SharedCapability:
      def append(events: Vector[Event]): Either[Problems, Unit]
      def page(query: Query): Either[Problems, Page]
      def first(subject: Subject): Either[Problems, Option[Event]]
      def prune(retention: Retention, now: At): Either[Problems, Count]

    object Journal:
      private def ordinary: String = "events-"
      private def problems: String = "problems-"
      private def suffix: String = ".jsonl"
      private val dated = """\d{4}-\d{2}-\d{2}""".r

      type Name = Name.T
      object Name extends Newtype[String, Pure]:
        def of(keeping: Keeping, day: Day): Name =
          val prefix = keeping match
            case Keeping.Ordinary => ordinary
            case Keeping.Problem  => problems
          carry(s"$prefix${Day.textOf(day)}$suffix")

        extension (name: Name)
          def day: Option[Day] =
            val text = unwrap(name)
            Vector(ordinary, problems)
              .find(text.startsWith)
              .map(prefix => text.stripPrefix(prefix).stripSuffix(suffix))
              .filter(found => text.endsWith(suffix) && dated.matches(found))
              .map(Day.lifted)

          def keeping: Keeping = if unwrap(name).startsWith(problems) then Keeping.Problem else Keeping.Ordinary

          private[log] def expired(retention: Retention, now: At): Boolean =
            day.exists(found => Day.textOf(found) < Day.textOf(retention.before(keeping, now).day))

    trait Recorder:
      def record(trace: Trace, actor: Actor, subjects: Vector[Subject], what: What): Unit

    object Recorder:
      def none: Recorder = new Recorder:
        def record(trace: Trace, actor: Actor, subjects: Vector[Subject], what: What): Unit = ()

    type At = At.T
    object At extends Newtype[Instant, Pure]:
      private def days: DateTimeFormatter = DateTimeFormatter.ofPattern("uuuu-MM-dd").withZone(ZoneOffset.UTC)
      private def stamps: DateTimeFormatter =
        DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss.SSSSSS'Z'").withZone(ZoneOffset.UTC)

      def of(clock: Clock): At = carry(clock.instant().truncatedTo(ChronoUnit.MICROS))

      private[log] def lifted(instant: Instant): At = carry(instant.truncatedTo(ChronoUnit.MICROS))
      private[log] def instantOf(at: At): Instant = unwrap(at)
      private[log] def minuteOf(at: At): At = carry(unwrap(at).truncatedTo(ChronoUnit.MINUTES))

      extension (at: At)
        def day: Day = Day.lifted(days.format(unwrap(at)))
        def stamp: Stamp = Stamp.lifted(stamps.format(unwrap(at)))
        def daysBefore(count: Retention.Days): At = carry(
          unwrap(at).minus(Retention.Days.counted(count), ChronoUnit.DAYS)
        )
        def minutesBefore(count: Retention.Minutes): At =
          carry(unwrap(at).minus(Retention.Minutes.counted(count), ChronoUnit.MINUTES))
        private[log] def isBefore(other: At): Boolean = unwrap(at).isBefore(unwrap(other))
        private[log] def isAfter(other: At): Boolean = unwrap(at).isAfter(unwrap(other))

    type Stamp = Stamp.T
    object Stamp extends Newtype[String, Pure]:
      private[log] def lifted(text: String): Stamp = carry(text)

    type Day = Day.T
    object Day extends Newtype[String, Pure]:
      private[log] def lifted(text: String): Day = carry(text)
      private[log] def textOf(day: Day): String = unwrap(day)

    enum Actor derives CanEqual:
      case Client, Worker, Server, Database

    enum Keeping derives CanEqual:
      case Ordinary, Problem

    enum Kind derives CanEqual:
      case RequestAnswered, RequestsCounted, ProviderCalled, Written, ProblemRaised, Lost, ToolCalled, WritesCounted,
        RequestAbandoned

    enum Change derives CanEqual:
      case Insert, Update, Delete, Truncate

    enum Loss derives CanEqual:
      case QueueFull, DatabaseBacklog

    enum Subject derives CanEqual:
      case Source(key: Key)
      case Job(key: Key)
      case AgentRun(key: Key)
      case Problem(id: ProblemId)
      case Request(trace: Id[Trace])

      def ref: Ref = Ref.of(this)

    type Ref = Ref.T
    object Ref extends Newtype[String, Pure]:
      private[Event] def of(subject: Subject): Ref = subject match
        case Subject.Source(key)   => carry(s"source:${Key.textOf(key)}")
        case Subject.Job(key)      => carry(s"job:${Key.textOf(key)}")
        case Subject.AgentRun(key) => carry(s"run:${Key.textOf(key)}")
        case Subject.Problem(id)   => carry(s"problem:${ProblemId.textOf(id)}")
        case Subject.Request(id)   => carry(s"request:${id.toString}")

    enum What derives CanEqual:
      case RequestAnswered(
          operation: Operation,
          method: Method,
          status: Status,
          ms: Millis,
          client: Option[Client],
          search: Option[Search]
      )
      case RequestAbandoned(operation: Operation, method: Method, ms: Millis)
      case RequestsCounted(operation: Operation, count: Count, failed: Count)
      case ProviderCalled(upstream: Upstream, host: Host, status: Option[Status], ms: Millis)
      case Written(table: Table, change: Change, rows: Option[Count], keys: Vector[Key])
      case ProblemRaised(id: Option[ProblemId], problem: ProblemCase)
      case Lost(count: Count, loss: Loss)
      case ToolCalled(tool: Tool)
      case WritesCounted(table: Table, change: Change, count: Count)

      def kind: Kind = this match
        case RequestAnswered(_, _, _, _, _, _) => Kind.RequestAnswered
        case RequestAbandoned(_, _, _)         => Kind.RequestAbandoned
        case RequestsCounted(_, _, _)          => Kind.RequestsCounted
        case ProviderCalled(_, _, _, _)        => Kind.ProviderCalled
        case Written(_, _, _, _)               => Kind.Written
        case ProblemRaised(_, _)               => Kind.ProblemRaised
        case Lost(_, _)                        => Kind.Lost
        case ToolCalled(_)                     => Kind.ToolCalled
        case WritesCounted(_, _, _)            => Kind.WritesCounted

      def keeping: Keeping = this match
        case RequestAnswered(_, _, status, _, _, _) => status.keeping
        case ProviderCalled(_, _, status, _)        => status.fold(Keeping.Problem)(_.keeping)
        case ProblemRaised(_, _)                    => Keeping.Problem
        case Lost(_, _)                             => Keeping.Problem
        case RequestAbandoned(_, _, _)              => Keeping.Ordinary
        case RequestsCounted(_, _, _)               => Keeping.Ordinary
        case Written(_, _, _, _)                    => Keeping.Ordinary
        case ToolCalled(_)                          => Keeping.Ordinary
        case WritesCounted(_, _, _)                 => Keeping.Ordinary

    type Operation = Operation.T
    object Operation extends Newtype[String, Pure]:
      extension (operation: Operation)
        def by(method: Method): Operation = carry(s"${Method.textOf(method)} ${unwrap(operation)}")

    type Method = Method.T
    object Method extends Newtype[String, Pure]:
      private[log] def textOf(method: Method): String = unwrap(method)

      extension (method: Method)
        def reading: Reading = unwrap(method) match
          case "GET" | "HEAD" => Reading.Reads
          case _              => Reading.Writes

    enum Reading derives CanEqual:
      case Reads, Writes

    type Status = Status.T
    object Status extends Newtype[Int, Pure]:
      private def firstServerError: Int = 500

      extension (status: Status)
        def keeping: Keeping = if unwrap(status) >= firstServerError then Keeping.Problem else Keeping.Ordinary

    type Millis = Millis.T
    object Millis extends Newtype[Long, Pure]:
      def between(started: At, ended: At): Millis =
        carry(Duration.between(At.instantOf(started), At.instantOf(ended)).toMillis)

    object Tally:
      def ordering: Ordering[Tally] =
        Ordering.by[Tally, (At, Table, Int)](tally => (tally.minute, tally.table, tally.change.ordinal))

    final case class Tally(minute: At, table: Table, change: Change, count: Count) derives CanEqual:
      def event(id: Id[Event], trace: Trace): Event =
        Event(
          id = id,
          at = minute,
          trace = trace,
          actor = Actor.Database,
          subjects = Vector.empty,
          what = What.WritesCounted(table = table, change = change, count = count)
        )

    type Count = Count.T
    object Count extends Newtype[Long, Pure]:
      def zero: Count = carry(0L)
      def one: Count = carry(1L)
      def sizeOf(events: Vector[?]): Count = carry(events.size.toLong)
      def sum(counts: Vector[Count]): Count = carry(counts.map(count => unwrap(count)).sum)
      private[log] def of(rows: Long): Count = carry(rows)
      private[log] def rowsOf(count: Count): Long = unwrap(count)

      extension (count: Count)
        def +(other: Count): Count = carry(unwrap(count) + unwrap(other))
        private[log] def positive: Boolean = unwrap(count) > 0L

    type Client = Client.T
    object Client extends Newtype[String, Pure]

    type Search = Search.T
    object Search extends Newtype[String, Pure]:
      private def longest: Int = 500

      extension (search: Search)
        def present: Option[Search] =
          val trimmed = unwrap(search).trim
          Option.when(trimmed.nonEmpty)(carry(trimmed.take(longest)))

    type Upstream = Upstream.T
    object Upstream extends Newtype[String, Pure]

    type Host = Host.T
    object Host extends Newtype[String, Pure]

    type Table = Table.T
    object Table extends Newtype[String, Pure]

    type Key = Key.T
    object Key extends Newtype[String, Pure]:
      private[log] def textOf(key: Key): String = unwrap(key)

      extension (key: Key)
        def present: Option[Key] =
          val trimmed = unwrap(key).trim
          Option.when(trimmed.nonEmpty)(carry(trimmed))

    type Tool = Tool.T
    object Tool extends Newtype[String, Pure]

    type ProblemId = ProblemId.T
    object ProblemId extends Newtype[String, Pure]:
      private[log] def textOf(id: ProblemId): String = unwrap(id)

      extension (id: ProblemId)
        def present: Option[ProblemId] =
          val trimmed = unwrap(id).trim
          Option.when(trimmed.nonEmpty)(carry(trimmed))
        def subject: Subject = Subject.Problem(id)

    type ProblemCase = ProblemCase.T
    object ProblemCase extends Newtype[String, Pure]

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

  final class InMemory(state: SharedState[State], journal: Event.Journal, clock: Clock, ids: IdSource)
      extends LogService:
    def staged(event: Event): Unit =
      val _ = state.updateAndGet(current =>
        State(events = current.events, staged = current.staged :+ event, tallies = current.tallies)
      )

    def tallied(tally: Event.Tally): Unit =
      val _ = state.updateAndGet(current =>
        State(events = current.events, staged = current.staged, tallies = current.tallies :+ tally)
      )

    def page(query: Query): Either[Problems, Page] =
      query.store match
        case Query.Store.File     => journal.page(query)
        case Query.Store.Database => Right(query.page(state.get().events, Page.Origin.Database))

    def around(problem: Event.ProblemId, limit: Query.Limit): Either[Problems, Page] = {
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
    }

    def store(pending: Vector[Event], staged: Query.Limit): Either[Problems, Vector[Event]] =
      state.joined {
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
      }

    def expire(retention: Retention): Either[Problems, Event.Count] =
      state.joined {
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
      }
