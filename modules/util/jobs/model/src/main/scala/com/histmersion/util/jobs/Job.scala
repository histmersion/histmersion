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
    updated: Job.Time
)

object Job:
  type Kind = Kind.T
  object Kind extends Newtype[String, Pure]

  type Progress = Progress.T
  object Progress extends Newtype[String, Pure]

  type Time = Time.T
  object Time extends Newtype[Instant, Pure]:
    private[jobs] def of(clock: Clock): Time = carry(clock.instant().truncatedTo(ChronoUnit.MICROS))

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
    def transition(moved: Job, from: Stage)(using WriteTx): Either[Problems, Job]
    def progress(noted: Job)(using WriteTx): Either[Problems, Job]

  def queued(id: Id[Job], kind: Kind, creator: Creator, at: Time): Job =
    Job(id = id, kind = kind, stage = Stage.Queued, progress = None, creator = creator, created = at, updated = at)

  extension (job: Job)
    def moved(expected: Stage, to: Stage, at: Time): Either[Problem, Job] =
      if Stage.swaps(current = job.stage, expected = expected, to = to) then
        Right(job.modify(_.stage).setTo(to).modify(_.progress).setTo(None).modify(_.updated).setTo(at))
      else if Stage.same(one = job.stage, other = expected) then Left(Problem.Disallowed(job.id))
      else Left(Problem.Moved(job.id))

    def noted(progress: Progress, at: Time): Either[Problem, Job] =
      if Stage.same(one = job.stage, other = Stage.Running) then
        Right(job.modify(_.progress).setTo(Some(progress)).modify(_.updated).setTo(at))
      else Left(Problem.Moved(job.id))
