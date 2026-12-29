package com.histmersion
package util.jobs

import domain.kernel.creator.Creator
import domain.kernel.database.Transactor
import domain.kernel.entity.{Id, IdSource}
import domain.kernel.problem.Problems
import util.database.SharedState
import util.jobs.verified.Stage
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*

import java.time.Clock
import java.util.UUID

import scala.util.Try

trait JobService:
  def create(kind: Job.Kind, creator: Creator, detail: Option[Job.Detail]): Either[Problems, Job]
  def find(job: Id[Job]): Either[Problems, Job]

  def findWritten(written: Job.Written): Either[Problems, Job] =
    Try(UUID.fromString(Job.Written.rawOf(written))).toOption
      .map(uuid => Id.of[Job](uuid))
      .fold[Either[Problems, Job]](Left(NonEmptyVector.one(Job.Problem.MissingText(written))))(find)
  def transition(job: Id[Job], expected: Stage, to: Stage): Either[Problems, Job]
  def stop(job: Id[Job], expected: Stage, stop: Job.Stop): Either[Problems, Job]
  def progress(job: Id[Job], note: Job.Progress): Either[Problems, Job]
  def detail(job: Id[Job], detail: Job.Detail): Either[Problems, Job]
  def output(job: Id[Job], output: Job.Output): Either[Problems, Job]
  def finished(
      job: Id[Job],
      summary: Option[Job.Progress],
      problems: Option[NonEmptyVector[Job.Entry]]
  ): Either[Problems, Job]
  def done(job: Id[Job], summary: Job.Progress): Either[Problems, Job]
  def failed(job: Id[Job], summary: Job.Progress, problems: NonEmptyVector[Job.Entry]): Either[Problems, Job]
  def interrupted(kind: Job.Kind): Either[Problems, Job.Count]
  def pending(kind: Job.Kind): Either[Problems, Vector[Job]]
  def completed(kind: Job.Kind): Either[Problems, Vector[Job]]
  def counts: Either[Problems, Job.Counts]
  def kinds: Either[Problems, Vector[Job.KindCount]]
  def page(query: Job.Query): Either[Problems, Job.Page]

object JobService:
  def apply(transactor: Transactor, repository: Job.Repository, clock: Clock, ids: IdSource): JobService =
    Implementation(transactor = transactor, repository = repository, clock = clock, ids = ids)

  private def missing(job: Id[Job]): Problems = NonEmptyVector.one(Job.Problem.Missing(job))

  private def present(job: Id[Job], found: Option[Job]): Either[Problems, Job] = found.toRight(missing(job))

  private def kept(problem: Job.Problem): Problems = NonEmptyVector.one(problem)

  final private class Implementation(transactor: Transactor, repository: Job.Repository, clock: Clock, ids: IdSource)
      extends JobService:
    def create(kind: Job.Kind, creator: Creator, detail: Option[Job.Detail]): Either[Problems, Job] =
      val job =
        Job.queued(
          id = ids.next[Job](),
          kind = kind,
          creator = creator,
          at = Job.Time.of(clock),
          detail = detail,
          problems = None
        )
      transactor.write(repository.insert(job))

    def find(job: Id[Job]): Either[Problems, Job] =
      transactor.read(repository.find(job)).flatMap(found => present(job, found))

    def transition(job: Id[Job], expected: Stage, to: Stage): Either[Problems, Job] =
      val at = Job.Time.of(clock)
      transactor.write(
        for
          current <- repository.locked(job).flatMap(found => present(job, found))
          moved <- current.moved(expected = expected, to = to, at = at).left.map(kept)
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

    def stop(job: Id[Job], expected: Stage, stop: Job.Stop): Either[Problems, Job] =
      val at = Job.Time.of(clock)
      transactor.write(
        for
          current <- repository.locked(job).flatMap(found => present(job, found))
          stopped <- current.stopped(expected, stop, at).left.map(kept)
          written <- repository.concluded(stopped, from = current.stage)
        yield written
      )

    def detail(job: Id[Job], detail: Job.Detail): Either[Problems, Job] =
      val at = Job.Time.of(clock)
      transactor.write(
        for
          current <- repository.locked(job).flatMap(found => present(job, found))
          written <- repository.detailed(current.modify(_.detail).setTo(Some(detail)).modify(_.updated).setTo(at))
        yield written
      )

    def output(job: Id[Job], output: Job.Output): Either[Problems, Job] =
      transactor.write {
        for
          current <- repository.locked(job).flatMap(found => present(job, found))
          _ <- Either.cond(Stage.same(one = current.stage, other = Stage.Running), (), kept(Job.Problem.Moved(job)))
          written <- repository.detailed(
            current.modify(_.output).setTo(output).modify(_.updated).setTo(Job.Time.of(clock))
          )
        yield written
      }

    def finished(
        job: Id[Job],
        summary: Option[Job.Progress],
        problems: Option[NonEmptyVector[Job.Entry]]
    ): Either[Problems, Job] =
      conclude(job, summary, if problems.isEmpty then Stage.Done else Stage.Failed, problems)

    def done(job: Id[Job], summary: Job.Progress): Either[Problems, Job] =
      conclude(job = job, summary = Some(summary), to = Stage.Done, problems = None)

    def failed(job: Id[Job], summary: Job.Progress, problems: NonEmptyVector[Job.Entry]): Either[Problems, Job] =
      conclude(job = job, summary = Some(summary), to = Stage.Failed, problems = Some(problems))

    private def conclude(
        job: Id[Job],
        summary: Option[Job.Progress],
        to: Stage,
        problems: Option[NonEmptyVector[Job.Entry]]
    ): Either[Problems, Job] =
      val at = Job.Time.of(clock)
      transactor.write(
        for
          current <- repository.locked(job).flatMap(found => present(job, found))
          moved <- current.moved(expected = Stage.Running, to = to, at = at).left.map(kept)
          noted = moved
            .modify(_.progress)
            .setTo(summary)
            .modify(_.problems)
            .setTo(problems)
          written <- repository.concluded(concluded = noted, from = current.stage)
        yield written
      )

    def interrupted(kind: Job.Kind): Either[Problems, Job.Count] =
      val at = Job.Time.of(clock)
      transactor.write(
        repository.unfinished(kind).flatMap { pending =>
          pending.foldLeft[Either[Problems, Job.Count]](Right(Job.Count(0))) { (prior, job) =>
            for
              count <- prior
              moved <- job.moved(expected = job.stage, to = Stage.Failed, at = at).left.map(kept)
              failed = moved.modify(_.problems).setTo(Some(NonEmptyVector.one(Job.Entry.interrupted)))
              _ <- repository.concluded(failed, job.stage)
            yield Job.Count.total(Vector(count, Job.Count(1)))
          }
        }
      )

    def pending(kind: Job.Kind): Either[Problems, Vector[Job]] = transactor.write(repository.unfinished(kind))

    def completed(kind: Job.Kind): Either[Problems, Vector[Job]] = transactor.read(repository.completed(kind))

    def counts: Either[Problems, Job.Counts] = transactor.read(repository.counts).map(Job.Counts.of)

    def kinds: Either[Problems, Vector[Job.KindCount]] = transactor.read(repository.kinds)

    def page(query: Job.Query): Either[Problems, Job.Page] = transactor.read(repository.page(query)).map(query.paged)

  final class InMemory(state: SharedState[Map[Id[Job], Job]], clock: Clock, ids: IdSource) extends JobService:
    def create(kind: Job.Kind, creator: Creator, detail: Option[Job.Detail]): Either[Problems, Job] =
      state.joined {
        val job =
          Job.queued(
            id = ids.next[Job](),
            kind = kind,
            creator = creator,
            at = Job.Time.of(clock),
            detail = detail,
            problems = None
          )
        val _ = state.updateAndGet(jobs => jobs.updated(job.id, job))
        Right(job)
      }

    def find(job: Id[Job]): Either[Problems, Job] =
      present(job, state.get().get(job))

    def transition(job: Id[Job], expected: Stage, to: Stage): Either[Problems, Job] =
      state.joined {
        val at = Job.Time.of(clock)
        changed(job)(_.moved(expected = expected, to = to, at = at))
      }

    def stop(job: Id[Job], expected: Stage, stop: Job.Stop): Either[Problems, Job] =
      state.joined {
        val at = Job.Time.of(clock)
        changed(job)(_.stopped(expected, stop, at))
      }

    def progress(job: Id[Job], note: Job.Progress): Either[Problems, Job] =
      state.joined {
        val at = Job.Time.of(clock)
        changed(job)(_.noted(progress = note, at = at))
      }

    def detail(job: Id[Job], detail: Job.Detail): Either[Problems, Job] =
      state.joined {
        changed(job)(j => Right(j.modify(_.detail).setTo(Some(detail))))
      }

    def output(job: Id[Job], output: Job.Output): Either[Problems, Job] = state.joined {
      changed(job)(current =>
        Either.cond(
          Stage.same(one = current.stage, other = Stage.Running),
          current.modify(_.output).setTo(output).modify(_.updated).setTo(Job.Time.of(clock)),
          Job.Problem.Moved(job)
        )
      )
    }

    def finished(
        job: Id[Job],
        summary: Option[Job.Progress],
        problems: Option[NonEmptyVector[Job.Entry]]
    ): Either[Problems, Job] = state.joined {
      conclude(job, summary, if problems.isEmpty then Stage.Done else Stage.Failed, problems)
    }

    def done(job: Id[Job], summary: Job.Progress): Either[Problems, Job] =
      state.joined {
        conclude(job = job, summary = Some(summary), to = Stage.Done, problems = None)
      }

    def failed(job: Id[Job], summary: Job.Progress, problems: NonEmptyVector[Job.Entry]): Either[Problems, Job] =
      state.joined {
        conclude(job = job, summary = Some(summary), to = Stage.Failed, problems = Some(problems))
      }

    private def conclude(
        job: Id[Job],
        summary: Option[Job.Progress],
        to: Stage,
        problems: Option[NonEmptyVector[Job.Entry]]
    ): Either[Problems, Job] =
      val at = Job.Time.of(clock)
      changed(job)(
        _.moved(expected = Stage.Running, to = to, at = at)
          .map(_.modify(_.progress).setTo(summary).modify(_.problems).setTo(problems))
      )

    def interrupted(kind: Job.Kind): Either[Problems, Job.Count] =
      state.joined {
        val at = Job.Time.of(clock)
        val before = state.getAndUpdate(jobs =>
          jobs.map { (id, job) =>
            val recovered =
              if job.unfinished(kind) then
                job
                  .moved(expected = job.stage, to = Stage.Failed, at = at)
                  .map(_.modify(_.problems).setTo(Some(NonEmptyVector.one(Job.Entry.interrupted))))
                  .getOrElse(job)
              else job
            id -> recovered
          }
        )
        Right(Job.Count.total(before.values.toVector.filter(_.unfinished(kind)).map(_ => Job.Count(1))))
      }

    def pending(kind: Job.Kind): Either[Problems, Vector[Job]] =
      state.joined {
        Right(state.get().values.toVector.filter(_.unfinished(kind)).sortBy(_.id.toString))
      }

    def completed(kind: Job.Kind): Either[Problems, Vector[Job]] =
      Right(
        state
          .get()
          .values
          .toVector
          .filter(job => job.kind == kind && Stage.same(one = job.stage, other = Stage.Done))
          .sortBy(job => (job.updated, job.id.toString))
          .reverse
      )

    def counts: Either[Problems, Job.Counts] =
      Right(Job.Counts.of(state.get().values.toVector.map(job => job.stage -> Job.Count(1))))

    def kinds: Either[Problems, Vector[Job.KindCount]] =
      Right(Job.KindCount.of(state.get().values.toVector.map(_.kind)))

    def page(query: Job.Query): Either[Problems, Job.Page] =
      Right(query.paged(state.get().values.toVector.filter(query.admits).sorted(using Job.Query.newestFirst)))

    private def changed(job: Id[Job])(change: Job -> Either[Job.Problem, Job]): Either[Problems, Job] =
      val before = state.getAndUpdate(jobs =>
        jobs.get(job).map(change) match
          case Some(Right(next)) => jobs.updated(job, next)
          case _                 => jobs
      )
      present(job, before.get(job)).flatMap(current => change(current).left.map(kept))
