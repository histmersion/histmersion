package com.histmersion.util.jobs

import com.histmersion.domain.kernel.creator.Creator
import com.histmersion.domain.kernel.database.{ReadTx, WriteTx}
import com.histmersion.domain.kernel.entity.Id
import com.histmersion.domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import com.histmersion.kernel.Newtype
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
    context: Job.Context = Job.Context.empty,
    errors: Vector[Job.Error] = Vector.empty
)

object Job:
  final case class Error(group: Error.Group, code: Error.Code, data: Error.Data, text: Error.Text) derives CanEqual
  object Error:
    type Group = Group.T
    object Group extends Newtype[String, Pure]
    type Code = Code.T
    object Code extends Newtype[String, Pure]
    type Data = Data.T
    object Data extends Newtype[String, Pure]
    type Text = Text.T
    object Text extends Newtype[String, Pure]
    def interrupted: Error = Error(Group("Run"), Code("Interrupted"), Data("{}"), Text("interrupted by a restart"))

  final case class Context(
      citekey: Option[Context.Citekey],
      sha256: Option[Context.Sha256],
      acquireItem: Option[Context.AcquireItem]
  ) derives CanEqual

  object Context:
    type Citekey = Citekey.T
    object Citekey extends Newtype[String, Pure]
    type Sha256 = Sha256.T
    object Sha256 extends Newtype[String, Pure]
    type AcquireItem = AcquireItem.T
    object AcquireItem extends Newtype[Int, Pure]
    def empty: Context = Context(None, None, None)

  type Kind = Kind.T
  object Kind extends Newtype[String, Pure]

  type Progress = Progress.T
  object Progress extends Newtype[String, Pure]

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
    case Moved(job: Id[Job])
    case Disallowed(job: Id[Job])

    def outcome: Outcome = this match
      case Missing(_)    => Outcome.NotFound
      case Moved(_)      => Outcome.Conflict
      case Disallowed(_) => Outcome.Conflict

  trait Repository:
    def insert(job: Job)(using WriteTx): Either[Problems, Job]
    def find(job: Id[Job])(using ReadTx): Either[Problems, Option[Job]]
    def locked(job: Id[Job])(using WriteTx): Either[Problems, Option[Job]]
    def unfinished(kind: Kind)(using WriteTx): Either[Problems, Vector[Job]]
    def transition(moved: Job, from: Stage)(using WriteTx): Either[Problems, Job]
    def progress(noted: Job)(using WriteTx): Either[Problems, Job]
    def counts(using ReadTx): Either[Problems, Vector[(Stage, Count)]]

  def queued(id: Id[Job], kind: Kind, creator: Creator, at: Time, context: Context = Context.empty): Job =
    Job(
      id = id,
      kind = kind,
      stage = Stage.Queued,
      progress = None,
      creator = creator,
      created = at,
      updated = at,
      context = context
    )

  extension (job: Job)
    def moved(
        expected: Stage,
        to: Stage,
        at: Time,
        note: Option[Progress] = None,
        errors: Vector[Error] = Vector.empty
    ): Either[Problem, Job] =
      if Stage.swaps(current = job.stage, expected = expected, to = to) then
        Right(
          job
            .modify(_.stage)
            .setTo(to)
            .modify(_.progress)
            .setTo(note)
            .modify(_.updated)
            .setTo(at)
            .modify(_.errors)
            .setTo(errors)
        )
      else if Stage.same(one = job.stage, other = expected) then Left(Problem.Disallowed(job.id))
      else Left(Problem.Moved(job.id))

    def noted(progress: Progress, at: Time): Either[Problem, Job] =
      if Stage.same(one = job.stage, other = Stage.Running) then
        Right(job.modify(_.progress).setTo(Some(progress)).modify(_.updated).setTo(at))
      else Left(Problem.Moved(job.id))

    private[jobs] def unfinished(kind: Kind): Boolean =
      job.kind == kind && (Stage.same(one = job.stage, other = Stage.Queued) ||
        Stage.same(one = job.stage, other = Stage.Running))
