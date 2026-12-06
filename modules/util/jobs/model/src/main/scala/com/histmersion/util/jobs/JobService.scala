package com.histmersion.util.jobs

import com.histmersion.domain.kernel.creator.Creator
import com.histmersion.domain.kernel.database.Transactor
import com.histmersion.domain.kernel.entity.{Id, IdSource}
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.util.jobs.verified.Stage
import com.histmersion.util.nonempty.NonEmptyVector
import java.time.Clock
import java.util.concurrent.atomic.AtomicReference

trait JobService:
  def create(kind: Job.Kind, creator: Creator, context: Job.Context = Job.Context.empty): Either[Problems, Job]
  def find(job: Id[Job]): Either[Problems, Job]
  def transition(
      job: Id[Job],
      expected: Stage,
      to: Stage,
      note: Option[Job.Progress] = None,
      errors: Vector[Job.Error] = Vector.empty
  ): Either[Problems, Job]
  def progress(job: Id[Job], note: Job.Progress): Either[Problems, Job]
  def counts: Either[Problems, Job.Counts]
  def interrupted(kind: Job.Kind): Either[Problems, Job.Count]

object JobService:
  def apply(transactor: Transactor, repository: Job.Repository, clock: Clock, ids: IdSource): JobService =
    Implementation(transactor = transactor, repository = repository, clock = clock, ids = ids)

  private def missing(job: Id[Job]): Problems = NonEmptyVector.one(Job.Problem.Missing(job))

  private def present(job: Id[Job], found: Option[Job]): Either[Problems, Job] = found.toRight(missing(job))

  private def kept(problem: Job.Problem): Problems = NonEmptyVector.one(problem)

  final private class Implementation(transactor: Transactor, repository: Job.Repository, clock: Clock, ids: IdSource)
      extends JobService:
    def create(kind: Job.Kind, creator: Creator, context: Job.Context): Either[Problems, Job] =
      val job =
        Job.queued(id = ids.next[Job](), kind = kind, creator = creator, at = Job.Time.of(clock), context = context)
      transactor.write(repository.insert(job))

    def find(job: Id[Job]): Either[Problems, Job] =
      transactor.read(repository.find(job)).flatMap(found => present(job, found))

    def transition(
        job: Id[Job],
        expected: Stage,
        to: Stage,
        note: Option[Job.Progress],
        errors: Vector[Job.Error]
    ): Either[Problems, Job] =
      val at = Job.Time.of(clock)
      transactor.write(
        for
          current <- repository.locked(job).flatMap(found => present(job, found))
          moved <- current.moved(expected = expected, to = to, at = at, note = note, errors = errors).left.map(kept)
          written <- repository.transition(moved = moved, from = current.stage)
        yield written
      )

    def progress(job: Id[Job], note: Job.Progress): Either[Problems, Job] =
      val at = Job.Time.of(clock)
      transactor.write(
        for
          current <- repository.locked(job).flatMap(found => present(job, found))
          noted <- current.noted(progress = note, at = at).left.map(kept)
          written <- repository.progress(noted)
        yield written
      )

    def interrupted(kind: Job.Kind): Either[Problems, Job.Count] =
      val at = Job.Time.of(clock)
      transactor.write(
        repository.unfinished(kind).flatMap { pending =>
          pending
            .foldLeft[Either[Problems, Vector[Job]]](Right(Vector.empty)) { (prior, job) =>
              for
                done <- prior
                moved <- job
                  .moved(expected = job.stage, to = Stage.Failed, at = at, errors = Vector(Job.Error.interrupted))
                  .left
                  .map(kept)
                written <- repository.transition(moved, job.stage)
              yield done :+ written
            }
            .map(failed => Job.Count.total(failed.map(_ => Job.Count(1))))
        }
      )

    def counts: Either[Problems, Job.Counts] = transactor.read(repository.counts).map(Job.Counts.of)

  final class InMemory(state: AtomicReference[Map[Id[Job], Job]], clock: Clock, ids: IdSource) extends JobService:
    def create(kind: Job.Kind, creator: Creator, context: Job.Context): Either[Problems, Job] =
      val job =
        Job.queued(id = ids.next[Job](), kind = kind, creator = creator, at = Job.Time.of(clock), context = context)
      val _ = state.updateAndGet(jobs => jobs.updated(job.id, job))
      Right(job)

    def find(job: Id[Job]): Either[Problems, Job] = present(job, state.get().get(job))

    def transition(
        job: Id[Job],
        expected: Stage,
        to: Stage,
        note: Option[Job.Progress],
        errors: Vector[Job.Error]
    ): Either[Problems, Job] =
      val at = Job.Time.of(clock)
      changed(job)(_.moved(expected = expected, to = to, at = at, note = note, errors = errors))

    def progress(job: Id[Job], note: Job.Progress): Either[Problems, Job] =
      val at = Job.Time.of(clock)
      changed(job)(_.noted(progress = note, at = at))

    def interrupted(kind: Job.Kind): Either[Problems, Job.Count] =
      val at = Job.Time.of(clock)
      val before = state.getAndUpdate(_.map { (id, job) =>
        id -> (if job.unfinished(kind) then
                 job
                   .moved(expected = job.stage, to = Stage.Failed, at = at, errors = Vector(Job.Error.interrupted))
                   .getOrElse(job)
               else job)
      })
      Right(Job.Count.total(before.values.toVector.filter(_.unfinished(kind)).map(_ => Job.Count(1))))

    def counts: Either[Problems, Job.Counts] =
      Right(Job.Counts.of(state.get().values.toVector.map(job => job.stage -> Job.Count(1))))

    private def changed(job: Id[Job])(change: Job => Either[Job.Problem, Job]): Either[Problems, Job] =
      val before = state.getAndUpdate(jobs =>
        jobs.get(job).map(change) match
          case Some(Right(next)) => jobs.updated(job, next)
          case _                 => jobs
      )
      present(job, before.get(job)).flatMap(current => change(current).left.map(kept))
