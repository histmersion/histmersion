package com.histmersion
package domain.media.imports

import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import kernel.boundary.faults.Faults
import operations.registry.Answers
import util.jobs.{Job, JobService}
import util.jobs.verified.Stage
import util.nonempty.NonEmptyVector

import io.scalaland.chimney.dsl.*

import java.util.concurrent.{ConcurrentHashMap, LinkedBlockingQueue}
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.locks.ReentrantLock

import scala.annotation.tailrec
import scala.caps.SharedCapability

final class MediaJobRunner(
    jobs: JobService,
    presentation: MediaJobRunner.Presentation,
    answers: Answers
) extends SharedCapability:
  private val queue = LinkedBlockingQueue[Id[Job]]()
  final private class Pending(val request: MediaJobs.Request, val worker: MediaJobs, val grant: Granted.MediaWrite)
  private val requests = ConcurrentHashMap[Id[Job], Pending]()
  private val cursors = ConcurrentHashMap[Id[Job], MediaJobs.Cursor]()
  private val stops = ConcurrentHashMap[Id[Job], Job.Stop]()
  private val lifecycle = ReentrantLock()
  private val synchronous = AtomicBoolean(false)

  private def locked[A](use: => A): A =
    lifecycle.lock()
    try use
    finally lifecycle.unlock()

  def control: Job.Control = Controlled()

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
      covers <- jobs.pending(MediaJobRunner.covers)
    yield imports ++ covers

  def start(request: MediaJobs.Request, worker: MediaJobs)(using grant: Granted.MediaWrite): Either[Problems, Job] =
    locked {
      for
        _ <- available
        started <- jobs
          .create(MediaJobRunner.imports.kind, request.requester, Some(presentation.detail(request, None)))
          .map { job =>
            val _ = requests.put(job.id, Pending(request, worker, grant))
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

  final private class Controlled extends Job.Control:
    def definition: Job.Kinds.Entry = MediaJobRunner.imports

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
              if !cursors.containsKey(fresh.id) then refused(Job.Control.Refusal.PausedBeforeRestart)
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

  final private class Steered(id: Id[Job]) extends MediaJobs.Control:
    def stop: Option[MediaJobs.Stop] = Option(stops.get(id)).map {
      case Job.Stop.Pause  => MediaJobs.Stop.Pause
      case Job.Stop.Cancel => MediaJobs.Stop.Cancel
    }
    def progress(report: MediaJobs.Report): Either[Problems, Unit] =
      jobs.progress(id, presentation.progress(report)).map(_ => ())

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
        val request = pending.request
        val steering = Steered(id)
        val result = try
          Option(cursors.get(id)) match
            case None         => pending.worker.run(request, steering)
            case Some(cursor) => pending.worker.resume(cursor, steering)
        catch case Faults.Caught(fault) => Left(NonEmptyVector.one(fault))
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
              jobs.failed(id, presentation.failure, entries)
            case Right(MediaJobs.Outcome.Finished(report)) =>
              for
                _ <- jobs.detail(id, presentation.detail(request, Some(report)))
                done <- jobs.done(id, presentation.progress(report))
              yield done
            case Right(MediaJobs.Outcome.Cancelled(report)) =>
              for
                _ <- jobs.detail(id, presentation.detail(request, Some(report)))
                stopped <- jobs.stop(id, expected = Stage.Running, stop = Job.Stop.Cancel)
              yield stopped
            case Right(MediaJobs.Outcome.Paused(cursor)) =>
              for
                _ <- jobs.detail(id, presentation.detail(request, Some(MediaJobs.Report(cursor.parts))))
                stopped <- jobs.stop(id, expected = Stage.Running, stop = Job.Stop.Pause)
              yield
                val _ = cursors.put(id, cursor)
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
    val _ = cursors.remove(id)
    val _ = stops.remove(id)
    val _ = queue.remove(id)
    ()

object MediaJobRunner:
  enum Problem extends KernelProblem derives CanEqual:
    case Busy
    def outcome: Outcome = Outcome.Conflict

  def imports: Job.Kinds.Entry =
    Job.Kinds.Entry(Job.Kind("media-import"), Job.Kinds.Name("Import pictures"), Job.Kinds.Stoppable.Yes)
  private def covers: Job.Kind = Job.Kind("media-covers")

  trait Presentation:
    def detail(request: MediaJobs.Request, report: Option[MediaJobs.Report]): Job.Detail
    def progress(report: MediaJobs.Report): Job.Progress
    def failure: Job.Progress
