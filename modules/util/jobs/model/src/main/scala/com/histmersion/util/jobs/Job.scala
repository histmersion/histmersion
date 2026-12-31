package com.histmersion
package util.jobs

import domain.kernel.creator.Creator
import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.entity.Id
import domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import kernel.Newtype
import util.jobs.verified.Stage
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

import java.time.{Clock, Instant, LocalDate, ZoneOffset}
import java.time.temporal.ChronoUnit
import java.util.{Locale, UUID}

import scala.caps.SharedCapability
import scala.util.Try

final case class Job(
    id: Id[Job],
    kind: Job.Kind,
    stage: Stage,
    progress: Option[Job.Progress],
    creator: Creator,
    created: Job.Time,
    updated: Job.Time,
    detail: Option[Job.Detail],
    output: Job.Output,
    problems: Option[NonEmptyVector[Job.Entry]]
)

object Job:
  type Result = Result.T
  object Result extends Newtype[String, Pure]:
    private[jobs] def lifted(raw: String): Result = carry(raw)
  type Digest = Digest.T
  object Digest extends Newtype[String, Pure]:
    private[jobs] def lifted(raw: String): Digest = carry(raw)
  final case class Output(result: Option[Result], sha256: Option[Digest]) derives CanEqual
  object Output:
    def empty: Output = Output(result = None, sha256 = None)

  trait Control extends SharedCapability:
    def definition: Kinds.Entry
    def control(job: Job, action: Control.Action): Either[Problems, Job]

  object Control:
    enum Action derives CanEqual:
      case Pause, Resume, Cancel

    enum Refusal derives CanEqual:
      case NotStoppable, Ended, AlreadyPaused, NotStarted, NotPaused, PausedBeforeRestart, Stopping, Busy

    enum Problem extends KernelProblem derives CanEqual:
      case Refused(job: Id[Job], action: Action, reason: Refusal)

      def outcome: Outcome = Outcome.Conflict

  final class Kinds[C^](contributions: Vector[Control^{C}], unstoppable: Vector[Kinds.Unstoppable])
      extends SharedCapability:
    def entries: Vector[Kinds.Entry] = controlled ++ unstoppable.map(_.entry)

    def controlled: Vector[Kinds.Entry] =
      val result = Vector.newBuilder[Kinds.Entry]
      var index = 0
      while index < contributions.size do
        result += contributions(index).definition
        index += 1
      result.result()

    def control(job: Job, action: Control.Action): Either[Problems, Job] =
      var index = 0
      while index < contributions.size && contributions(index).definition.kind != job.kind do index += 1
      if index < contributions.size && contributions(index).definition.stoppable == Kinds.Stoppable.Yes then
        contributions(index).control(job, action)
      else Left(NonEmptyVector.one(Control.Problem.Refused(job.id, action, Control.Refusal.NotStoppable)))

    def named(kind: Kind): Kinds.Entry =
      entries
        .find(_.kind == kind)
        .getOrElse(Kinds.Entry(kind, Kinds.Name.unregistered(kind), Kinds.Stoppable.No))

  object Kinds:
    final case class Entry(kind: Kind, name: Name, stoppable: Stoppable) derives CanEqual

    final case class Unstoppable(kind: Kind, name: Name) derives CanEqual:
      def entry: Entry = Entry(kind, name, Stoppable.No)

    type Name = Name.T
    object Name extends Newtype[String, Pure]:
      private[jobs] def unregistered(kind: Kind): Name = carry(Kind.words(kind))

    enum Stoppable derives CanEqual:
      case Yes, No

  type Kind = Kind.T
  object Kind extends Newtype[String, Pure]:
    def agentRuns: Kind = carry("agent")
    private[jobs] def lifted(raw: String): Kind = carry(raw)
    private[jobs] def words(kind: Kind): String =
      val spaced = unwrap(kind).replace('-', ' ').replace('_', ' ')
      spaced.take(1).toUpperCase(Locale.ROOT) + spaced.drop(1)

  type Written = Written.T
  object Written extends Newtype[String, Pure]:
    private[jobs] def lifted(raw: String): Written = carry(raw)
    private[jobs] def rawOf(value: Written.T): String = unwrap(value)

  type Progress = Progress.T
  object Progress extends Newtype[String, Pure]:
    private[jobs] def lifted(raw: String): Progress = carry(raw)
    private[jobs] def stopped(stop: Stop, last: Option[Progress]): Progress =
      val action = stop match
        case Stop.Pause  => "paused"
        case Stop.Cancel => "cancelled"
      carry(last.map(note => unwrap(note)).map(_.trim).filter(_.nonEmpty).fold(action)(note => s"$action after: $note"))

  enum Stop derives CanEqual:
    case Pause, Cancel

    private[jobs] def stage: Stage = this match
      case Pause  => Stage.Paused
      case Cancel => Stage.Cancelled

  type Detail = Detail.T
  object Detail extends Newtype[String, Pure]:
    private[jobs] def lifted(raw: String): Detail = carry(raw)
    private[jobs] def rawOf(detail: Detail): String = unwrap(detail)

  final case class Entry(group: Entry.Group, `case`: Entry.Case, text: Entry.Text) derives CanEqual

  object Entry:
    def interrupted: Entry = Entry(Group("Run"), Case("Interrupted"), Text("interrupted by a restart"))
    def cancelled: Entry = Entry(Group("Job"), Case("Cancelled"), Text("cancelled by a person"))

    type Group = Group.T
    object Group extends Newtype[String, Pure]:
      private[jobs] def lifted(raw: String): Group = carry(raw)

    type Case = Case.T
    object Case extends Newtype[String, Pure]:
      private[jobs] def lifted(raw: String): Case = carry(raw)

    type Text = Text.T
    object Text extends Newtype[String, Pure]:
      private[jobs] def lifted(raw: String): Text = carry(raw)

  type Time = Time.T
  object Time extends Newtype[Instant, Pure]:
    private[jobs] def of(clock: Clock): Time = carry(clock.instant().truncatedTo(ChronoUnit.MICROS))
    private[jobs] def at(instant: Instant): Time = carry(instant)
    private[jobs] def instantOf(time: Time): Instant = unwrap(time)

  final case class Query(
      kind: Option[Kind],
      stage: Option[Stage],
      limit: Limit,
      before: Option[Cursor],
      since: Option[Time],
      until: Option[Time],
      subject: Option[Subject]
  ) derives CanEqual:
    private[jobs] def admits(job: Job): Boolean =
      job.kind != Kind.agentRuns &&
        kind.forall(_ == job.kind) &&
        stage.forall(wanted => Stage.same(one = wanted, other = job.stage)) &&
        before.forall(_.precedes(job)) &&
        since.forall(start => !Time.instantOf(job.created).isBefore(Time.instantOf(start))) &&
        until.forall(end => Time.instantOf(job.created).isBefore(Time.instantOf(end))) &&
        subject.forall(_.matches(job))

    def paged(newestFirst: Vector[Job]): Page =
      val (rows, rest) = newestFirst.splitAt(Limit.rowsOf(limit))
      Page(jobs = rows, next = if rest.isEmpty then None else rows.lastOption.map(Cursor.of))

  object Query:
    def newestFirst: Ordering[Job] =
      Ordering
        .by[Job, Instant](job => Time.instantOf(job.created))
        .orElse(Ordering.fromLessThan[Job]((one, other) => one.id.precedes(other.id)))
        .reverse

  final case class Page(jobs: Vector[Job], next: Option[Cursor]) derives CanEqual

  final case class Cursor(created: Time, id: Id[Job]) derives CanEqual:
    private[jobs] def precedes(job: Job): Boolean =
      Time.instantOf(job.created).isBefore(Time.instantOf(created)) ||
        (job.created == created && job.id.precedes(id))

  object Cursor:
    def of(job: Job): Cursor = Cursor(created = job.created, id = job.id)

  type CursorText = CursorText.T
  object CursorText extends Newtype[String, Pure]:
    private val uuid = "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}".r

    def of(cursor: Cursor): CursorText = carry(Time.instantOf(cursor.created).toString + "~" + cursor.id.toString)

    extension (text: CursorText)
      def present: Option[CursorText] =
        val trimmed = unwrap(text).trim
        Option.when(trimmed.nonEmpty)(carry(trimmed))

      def read: Option[Cursor] = unwrap(text).trim.split("~", 2) match
        case Array(at, id) if uuid.matches(id) =>
          Try(Instant.parse(at)).toOption.map(instant =>
            Cursor(created = Time.at(instant), id = Id.of[Job](UUID.fromString(id)))
          )
        case _ => None

      def written: Written = Written.lifted(unwrap(text))

  type Subject = Subject.T
  object Subject extends Newtype[String, Pure]:
    extension (subject: Subject)
      def present: Option[Subject] =
        val trimmed = unwrap(subject).trim
        Option.when(trimmed.nonEmpty)(carry(trimmed))

      private[jobs] def matches(job: Job): Boolean =
        val needle = unwrap(subject).toLowerCase(Locale.ROOT)
        job.id.toString.startsWith(needle) ||
        job.detail.exists(detail => Detail.rawOf(detail).toLowerCase(Locale.ROOT).contains(needle))

  type Bound = Bound.T
  object Bound extends Newtype[String, Pure]:
    private val relative = "([0-9]{1,6})([dhm])".r

    enum Side derives CanEqual:
      case Start, End

    extension (bound: Bound)
      def present: Option[Bound] =
        val trimmed = unwrap(bound).trim
        Option.when(trimmed.nonEmpty)(carry(trimmed))

      def at(side: Side, now: Time): Option[Time] =
        val raw = unwrap(bound).trim
        val read = raw.toLowerCase(Locale.ROOT) match
          case relative(number: String, unit: String) =>
            Some(
              Time
                .instantOf(now)
                .minus(
                  number.toLong,
                  unit match
                    case "d" => ChronoUnit.DAYS
                    case "h" => ChronoUnit.HOURS
                    case _   => ChronoUnit.MINUTES
                )
            )
          case _ =>
            Try(Instant.parse(raw)).toOption.orElse(
              Try(LocalDate.parse(raw)).toOption.map(day =>
                (if side == Side.End then day.plusDays(1) else day).atStartOfDay(ZoneOffset.UTC).toInstant
              )
            )
        read.map(Time.at)

      def written: Written = Written.lifted(unwrap(bound))

  type StatusText = StatusText.T
  object StatusText extends Newtype[String, Pure]:
    extension (text: StatusText)
      def present: Option[StatusText] =
        val trimmed = unwrap(text).trim
        Option.when(trimmed.nonEmpty)(carry(trimmed))

      def stage: Option[Stage] = unwrap(text).trim.toLowerCase(Locale.ROOT) match
        case "queued"    => Some(Stage.Queued)
        case "running"   => Some(Stage.Running)
        case "paused"    => Some(Stage.Paused)
        case "done"      => Some(Stage.Done)
        case "failed"    => Some(Stage.Failed)
        case "cancelled" => Some(Stage.Cancelled)
        case _           => None

      def written: Written = Written.lifted(unwrap(text))

  final case class Limits(standard: Limit, most: Limit) derives CanEqual:
    def clamped(asked: Option[Limit]): Limit = Limit.between(asked = asked.getOrElse(standard), most = most)

  type Limit = Limit.T
  object Limit extends Newtype[Int, Pure]:
    private[jobs] def between(asked: Limit, most: Limit): Limit = carry(unwrap(asked).max(1).min(unwrap(most).max(1)))
    private[jobs] def rowsOf(limit: Limit): Int = unwrap(limit)

    extension (limit: Limit) def andOne: Limit = carry(unwrap(limit) + 1)

  type Count = Count.T
  object Count extends Newtype[Int, Pure]:
    def total(counts: Vector[Count]): Count = carry(counts.map(count => unwrap(count)).sum)
    def tallied[A](values: Vector[A]): Count = carry(values.size)

  final case class Counts(queued: Count, running: Count, paused: Count, done: Count, failed: Count, cancelled: Count)
      derives CanEqual

  final case class KindCount(kind: Kind, count: Count) derives CanEqual

  object KindCount:
    def of(kinds: Vector[Kind]): Vector[KindCount] =
      kinds.distinct.sorted.map(kind => KindCount(kind, Count.tallied(kinds.filter(_ == kind))))

  object Counts:
    def none: Counts = of(Vector.empty)

    def of(tallies: Vector[(Stage, Count)]): Counts =
      def at(stage: Stage): Count =
        Count.total(tallies.collect { case (tallied, count) if Stage.same(one = tallied, other = stage) => count })
      Counts(
        queued = at(Stage.Queued),
        running = at(Stage.Running),
        paused = at(Stage.Paused),
        done = at(Stage.Done),
        failed = at(Stage.Failed),
        cancelled = at(Stage.Cancelled)
      )

  enum Problem extends KernelProblem derives CanEqual:
    case Missing(job: Id[Job])
    case MissingText(written: Written)
    case Moved(job: Id[Job])
    case Disallowed(job: Id[Job])
    case MalformedDetail(job: Id[Job])
    case UnknownStatus(asked: Written)
    case UnreadableCursor(asked: Written)
    case UnreadableBound(asked: Written)

    def outcome: Outcome = this match
      case Missing(_)          => Outcome.NotFound
      case MissingText(_)      => Outcome.NotFound
      case Moved(_)            => Outcome.Conflict
      case Disallowed(_)       => Outcome.Conflict
      case MalformedDetail(_)  => Outcome.Fault
      case UnknownStatus(_)    => Outcome.Usage
      case UnreadableCursor(_) => Outcome.Usage
      case UnreadableBound(_)  => Outcome.Usage

  trait Repository:
    def insert(job: Job)(using WriteTx): Either[Problems, Job]
    def find(job: Id[Job])(using ReadTx): Either[Problems, Option[Job]]
    def locked(job: Id[Job])(using WriteTx): Either[Problems, Option[Job]]
    def unfinished(kind: Kind)(using WriteTx): Either[Problems, Vector[Job]]
    def completed(kind: Kind)(using ReadTx): Either[Problems, Vector[Job]]
    def transition(moved: Job, from: Stage)(using WriteTx): Either[Problems, Job]
    def concluded(concluded: Job, from: Stage)(using WriteTx): Either[Problems, Job]
    def progress(noted: Job)(using WriteTx): Either[Problems, Job]
    def detailed(job: Job)(using WriteTx): Either[Problems, Job]
    def counts(using ReadTx): Either[Problems, Vector[(Stage, Count)]]
    def kinds(using ReadTx): Either[Problems, Vector[KindCount]]
    def page(query: Query)(using ReadTx): Either[Problems, Vector[Job]]

  def queued(
      id: Id[Job],
      kind: Kind,
      creator: Creator,
      at: Time,
      detail: Option[Detail],
      problems: Option[NonEmptyVector[Entry]]
  ): Job =
    Job(
      id = id,
      kind = kind,
      stage = Stage.Queued,
      progress = None,
      creator = creator,
      created = at,
      updated = at,
      detail = detail,
      output = Output.empty,
      problems = problems
    )

  extension (job: Job)
    private[jobs] def unfinished(kind: Kind): Boolean =
      job.kind == kind && (Stage.same(one = job.stage, other = Stage.Queued) ||
        Stage.same(one = job.stage, other = Stage.Running))

    def moved(expected: Stage, to: Stage, at: Time): Either[Problem, Job] =
      if Stage.swaps(current = job.stage, expected = expected, to = to) then
        Right(job.modify(_.stage).setTo(to).modify(_.progress).setTo(None).modify(_.updated).setTo(at))
      else if Stage.same(one = job.stage, other = expected) then Left(Problem.Disallowed(job.id))
      else Left(Problem.Moved(job.id))

    def stopped(expected: Stage, stop: Stop, at: Time): Either[Problem, Job] =
      job.moved(expected = expected, to = stop.stage, at = at).map { moved =>
        moved
          .modify(_.progress)
          .setTo(Some(Progress.stopped(stop, job.progress)))
          .modify(_.problems)
          .setTo(if stop == Stop.Cancel then Some(NonEmptyVector.one(Entry.cancelled)) else job.problems)
      }

    def noted(progress: Progress, at: Time): Either[Problem, Job] =
      if Stage.same(one = job.stage, other = Stage.Running) then
        Right(job.modify(_.progress).setTo(Some(progress)).modify(_.updated).setTo(at))
      else Left(Problem.Moved(job.id))
