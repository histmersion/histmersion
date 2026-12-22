package com.histmersion
package domain.media.imports

import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import kernel.boundary.faults.Faults
import operations.registry.Answers
import util.database.Writes
import util.jobs.{Job, JobService}
import util.jobs.verified.Stage
import util.nonempty.NonEmptyVector

import io.scalaland.chimney.dsl.*

import java.util.concurrent.{ConcurrentHashMap, LinkedBlockingQueue}
import java.util.concurrent.atomic.{AtomicBoolean, AtomicReference}
import java.util.concurrent.locks.ReentrantLock

import scala.annotation.tailrec
import scala.caps.SharedCapability

final class MediaJobRunner(
    jobs: JobService,
    presentation: MediaJobRunner.Presentation,
    answers: Answers,
    admission: Writes.Admission = Writes.open
) extends SharedCapability:
  private val queue = LinkedBlockingQueue[Id[Job]]()
  final private class Pending(val work: MediaJobRunner.Work, val grant: Granted.MediaWrite)
  private val requests = ConcurrentHashMap[Id[Job], Pending]()
  private val stops = ConcurrentHashMap[Id[Job], Job.Stop]()
  private val lifecycle = ReentrantLock()
  private val synchronous = AtomicBoolean(false)

  private def locked[A](use: => A): A =
    lifecycle.lock()
    try use
    finally lifecycle.unlock()

  def control: Job.Control = Controlled(MediaJobRunner.imports)
  def coverControl: Job.Control = Controlled(MediaJobRunner.covers)

  def exclusive[A](use: => Either[Problems, A]): Either[Problems, A] =
    val admitted = locked {
      available.map(_ => synchronous.set(true))
    }
    admitted.flatMap { _ =>
      try use
      finally synchronous.set(false)
    }

  private def available: Either[Problems, Unit] =
    if synchronous.get() then Left(NonEmptyVector.one(MediaJobRunner.Problem.Busy))
    else
      active.flatMap { pending =>
        pending.headOption match
          case None           => Right(())
          case Some(existing) =>
            Left(
              NonEmptyVector.one(
                Job.Control.Problem.Refused(existing.id, Job.Control.Action.Resume, Job.Control.Refusal.Busy)
              )
            )
      }

  private def active: Either[Problems, Vector[Job]] =
    for
      imports <- jobs.pending(MediaJobRunner.imports.kind)
      covers <- jobs.pending(MediaJobRunner.covers.kind)
    yield imports ++ covers

  def start(request: MediaJobs.Request, worker: MediaJobs)(using grant: Granted.MediaWrite): Either[Problems, Job] =
    enqueue(MediaJobRunner.imports.kind, request.requester, Importing(request, worker))

  def startCovers(requester: Creator, work: MediaJobRunner.Work)(using
      Granted.MediaWrite
  ): Either[Problems, Job] = enqueue(MediaJobRunner.covers.kind, requester, work)

  private def enqueue(kind: Job.Kind, requester: Creator, work: MediaJobRunner.Work)(using
      grant: Granted.MediaWrite
  ): Either[Problems, Job] =
    locked {
      for
        _ <- available
        started <- jobs
          .create(kind, requester, Some(work.detail))
          .map { job =>
            val _ = requests.put(job.id, Pending(work, grant))
            val _ = queue.add(job.id)
            job
          }
      yield started
    }

  def drain(): Either[Problems, Unit] =
    @tailrec def next(failed: Vector[KernelProblem]): Vector[KernelProblem] =
      Option(queue.poll()) match
        case None     => failed
        case Some(id) =>
          run(id) match
            case Right(())      => next(failed)
            case Left(problems) => next(failed ++ problems.toVector)
    NonEmptyVector.from(next(Vector.empty)).toLeft(())

  def next(): Either[Problems, Unit] = run(queue.take())

  def run(failed: Problems => Unit): Unit =
    while true do next().left.foreach(failed)

  final private class Controlled(val definition: Job.Kinds.Entry) extends Job.Control:

    def control(job: Job, action: Job.Control.Action): Either[Problems, Job] = locked {
      jobs.find(job.id).flatMap { fresh =>
        def refused(reason: Job.Control.Refusal): Either[Problems, Job] =
          Left(NonEmptyVector.one(Job.Control.Problem.Refused(fresh.id, action, reason)))
        if fresh.kind != definition.kind then refused(Job.Control.Refusal.NotStoppable)
        else if Stage.isTerminal(fresh.stage) then refused(Job.Control.Refusal.Ended)
        else
          (action, fresh.stage) match
            case (Job.Control.Action.Pause, Stage.Running) =>
              if Option(stops.get(fresh.id)).contains(Job.Stop.Cancel) then refused(Job.Control.Refusal.Stopping)
              else
                val _ = stops.put(fresh.id, Job.Stop.Pause)
                Right(fresh)
            case (Job.Control.Action.Pause, Stage.Paused)  => refused(Job.Control.Refusal.AlreadyPaused)
            case (Job.Control.Action.Pause, _)             => refused(Job.Control.Refusal.NotStarted)
            case (Job.Control.Action.Resume, Stage.Paused) =>
              if !requests.containsKey(fresh.id) then refused(Job.Control.Refusal.PausedBeforeRestart)
              else
                active.flatMap { pending =>
                  if pending.nonEmpty || synchronous.get() then refused(Job.Control.Refusal.Busy)
                  else
                    jobs.transition(fresh.id, expected = Stage.Paused, to = Stage.Running).map { running =>
                      val _ = stops.remove(fresh.id)
                      val _ = queue.add(fresh.id)
                      running
                    }
                }
            case (Job.Control.Action.Resume, _)             => refused(Job.Control.Refusal.NotPaused)
            case (Job.Control.Action.Cancel, Stage.Running) =>
              val _ = stops.put(fresh.id, Job.Stop.Cancel)
              Right(fresh)
            case (Job.Control.Action.Cancel, stage) =>
              jobs.stop(fresh.id, expected = stage, stop = Job.Stop.Cancel).map { cancelled =>
                forget(fresh.id)
                cancelled
              }
      }
    }

  final private class Steered(id: Id[Job]) extends MediaJobRunner.Steering:
    def stop: Option[Job.Stop] = Option(stops.get(id))
    def progress(summary: Job.Progress): Either[Problems, Unit] = jobs.progress(id, summary).map(_ => ())

  final private class Importing(request: MediaJobs.Request, worker: MediaJobs) extends MediaJobRunner.Work:
    private val cursor = AtomicReference(Option.empty[MediaJobs.Cursor])
    def detail: Job.Detail = presentation.detail(request, None)
    def failure: Job.Progress = presentation.failure
    def execute(control: MediaJobRunner.Steering)(using Granted.MediaWrite): Either[Problems, MediaJobRunner.Result] =
      val steering = new MediaJobs.Control:
        def stop: Option[MediaJobs.Stop] = control.stop.map {
          case Job.Stop.Pause  => MediaJobs.Stop.Pause
          case Job.Stop.Cancel => MediaJobs.Stop.Cancel
        }
        def progress(report: MediaJobs.Report): Either[Problems, Unit] = control.progress(presentation.progress(report))
      val result = cursor.get() match
        case None        => worker.run(request, steering)
        case Some(saved) => worker.resume(saved, steering)
      result.map {
        case MediaJobs.Outcome.Finished(report) =>
          MediaJobRunner.Result.Finished(presentation.detail(request, Some(report)), presentation.progress(report))
        case MediaJobs.Outcome.Cancelled(report) =>
          MediaJobRunner.Result.Cancelled(presentation.detail(request, Some(report)), presentation.progress(report))
        case MediaJobs.Outcome.Paused(saved) =>
          cursor.set(Some(saved))
          val report = MediaJobs.Report(saved.parts)
          MediaJobRunner.Result.Paused(presentation.detail(request, Some(report)), presentation.progress(report))
      }

  private def run(id: Id[Job]): Either[Problems, Unit] =
    val claimed = locked {
      Option(requests.get(id)) match
        case None          => Right(None)
        case Some(request) =>
          jobs.find(id).flatMap { job =>
            if Stage.same(one = job.stage, other = Stage.Queued) then
              jobs.transition(id, expected = Stage.Queued, to = Stage.Running).map(started => Some((started, request)))
            else if Stage.same(one = job.stage, other = Stage.Running) then Right(Some((job, request)))
            else Right(None)
          }
    }
    claimed.flatMap {
      case None                 => Right(())
      case Some((job, pending)) =>
        given Granted.MediaWrite = pending.grant
        val steering = Steered(id)
        val result = admission
          .lease()
          .flatMap(lease =>
            lease(
              try pending.work.execute(steering)
              catch case Faults.Caught(fault) => Left(NonEmptyVector.one(fault))
            ).flatten
          )
        locked {
          val saved = result match
            case Left(problems) =>
              val entries = problems.map(problem =>
                answers
                  .wire(problem)
                  .into[Job.Entry]
                  .withFieldComputed(_.group, p => Job.Entry.Group.lift.carried(p.group))
                  .withFieldComputed(_.`case`, p => Job.Entry.Case.lift.carried(p.`case`))
                  .withFieldComputed(_.text, p => Job.Entry.Text.lift.carried(p.text))
                  .transform
              )
              jobs.failed(id, pending.work.failure, entries)
            case Right(MediaJobRunner.Result.Finished(detail, progress)) =>
              for
                _ <- jobs.detail(id, detail)
                done <- jobs.done(id, progress)
              yield done
            case Right(MediaJobRunner.Result.Cancelled(detail, progress)) =>
              for
                _ <- jobs.detail(id, detail)
                _ <- jobs.progress(id, progress)
                stopped <- jobs.stop(id, expected = Stage.Running, stop = Job.Stop.Cancel)
              yield stopped
            case Right(MediaJobRunner.Result.Paused(detail, progress)) =>
              for
                _ <- jobs.detail(id, detail)
                _ <- jobs.progress(id, progress)
                stopped <- jobs.stop(id, expected = Stage.Running, stop = Job.Stop.Pause)
              yield
                val _ = stops.remove(id)
                stopped
          saved.map { stored =>
            if Stage.isTerminal(stored.stage) then forget(job.id)
            ()
          }
        }
    }

  private def forget(id: Id[Job]): Unit =
    val _ = requests.remove(id)
    val _ = stops.remove(id)
    val _ = queue.remove(id)
    ()

object MediaJobRunner:
  enum Problem extends KernelProblem derives CanEqual:
    case Busy
    def outcome: Outcome = Outcome.Conflict

  def imports: Job.Kinds.Entry =
    Job.Kinds.Entry(Job.Kind("media-import"), Job.Kinds.Name("Fetch pictures"), Job.Kinds.Stoppable.Yes)
  def covers: Job.Kinds.Entry =
    Job.Kinds.Entry(
      Job.Kind("media-covers"),
      Job.Kinds.Name("Fetch source covers"),
      Job.Kinds.Stoppable.Yes
    )

  trait Work extends SharedCapability:
    def detail: Job.Detail
    def failure: Job.Progress
    def execute(control: Steering)(using Granted.MediaWrite): Either[Problems, Result]

  trait Steering extends SharedCapability:
    def stop: Option[Job.Stop]
    def progress(summary: Job.Progress): Either[Problems, Unit]

  enum Result:
    case Finished(detail: Job.Detail, progress: Job.Progress)
    case Paused(detail: Job.Detail, progress: Job.Progress)
    case Cancelled(detail: Job.Detail, progress: Job.Progress)

  trait Presentation:
    def detail(request: MediaJobs.Request, report: Option[MediaJobs.Report]): Job.Detail
    def progress(report: MediaJobs.Report): Job.Progress
    def failure: Job.Progress
