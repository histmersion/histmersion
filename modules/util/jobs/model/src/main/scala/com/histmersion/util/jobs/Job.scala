package com.histmersion.util.jobs

import com.histmersion.domain.kernel.creator.Creator
import com.histmersion.domain.kernel.database.{ReadTx, WriteTx}
import com.histmersion.domain.kernel.entity.Id
import com.histmersion.domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import com.histmersion.kernel.Newtype
import com.histmersion.util.nonempty.NonEmptyVector
import com.histmersion.util.jobs.verified.Stage
import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import java.time.{Clock, Instant}
import java.time.temporal.ChronoUnit

final case class Job(
    id: Id[Job],
    kind: Job.Kind,
    stage: Stage,
    progress: Option[Job.Progress],
    creator: Creator,
    created: Job.Time,
    updated: Job.Time,
    detail: Option[Job.Detail],
    problems: Option[NonEmptyVector[Job.Entry]]
)

object Job:
  type Kind = Kind.T
  object Kind extends Newtype[String, Pure]:
    private[jobs] def lifted(raw: String): Kind = carry(raw)

  type Written = Written.T
  object Written extends Newtype[String, Pure]:
    private[jobs] def lifted(raw: String): Written = carry(raw)
    private[jobs] def rawOf(value: Written.T): String = unwrap(value)

  type Progress = Progress.T
  object Progress extends Newtype[String, Pure]:
    private[jobs] def lifted(raw: String): Progress = carry(raw)

  type Detail = Detail.T
  object Detail extends Newtype[String, Pure]:
    private[jobs] def lifted(raw: String): Detail = carry(raw)

  final case class Entry(group: Entry.Group, `case`: Entry.Case, text: Entry.Text) derives CanEqual

  object Entry:
    def interrupted: Entry = Entry(Group("Run"), Case("Interrupted"), Text("interrupted by a restart"))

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

  type Count = Count.T
  object Count extends Newtype[Int, Pure]:
    def total(counts: Vector[Count]): Count = carry(counts.map(count => unwrap(count)).sum)

  final case class Counts(queued: Count, running: Count, paused: Count, done: Count, failed: Count, cancelled: Count)
      derives CanEqual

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

    def outcome: Outcome = this match
      case Missing(_)     => Outcome.NotFound
      case MissingText(_) => Outcome.NotFound
      case Moved(_)       => Outcome.Conflict
      case Disallowed(_)  => Outcome.Conflict

  trait Repository:
    def insert(job: Job)(using WriteTx): Either[Problems, Job]
    def find(job: Id[Job])(using ReadTx): Either[Problems, Option[Job]]
    def locked(job: Id[Job])(using WriteTx): Either[Problems, Option[Job]]
    def unfinished(kind: Kind)(using WriteTx): Either[Problems, Vector[Job]]
    def transition(moved: Job, from: Stage)(using WriteTx): Either[Problems, Job]
    def concluded(concluded: Job, from: Stage)(using WriteTx): Either[Problems, Job]
    def progress(noted: Job)(using WriteTx): Either[Problems, Job]
    def detailed(job: Job)(using WriteTx): Either[Problems, Job]
    def counts(using ReadTx): Either[Problems, Vector[(Stage, Count)]]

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

    def noted(progress: Progress, at: Time): Either[Problem, Job] =
      if Stage.same(one = job.stage, other = Stage.Running) then
        Right(job.modify(_.progress).setTo(Some(progress)).modify(_.updated).setTo(at))
      else Left(Problem.Moved(job.id))
