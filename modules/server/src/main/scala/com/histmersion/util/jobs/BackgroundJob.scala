package com.histmersion
package util.jobs
import com.histmersion.util.problem.ProblemLog
import com.histmersion.util.problem.{Legacy, Problem, Problems, Raised}

import com.histmersion.util.database.Transactor

import com.histmersion.config.*
import com.histmersion.domain.*
import com.histmersion.util.jobs.JobRepo

import java.util.concurrent.atomic.AtomicReference
import javax.sql.DataSource
import com.histmersion.api.jobs.{JobDetail, JobInfo, JobState}
import com.histmersion.api.Api
import io.github.iltotore.iron.constraint.any.Pure
import scala.annotation.{nowarn, tailrec}
import scala.util.control.NonFatal
import com.histmersion.util.database.WritePermit
import com.histmersion.domain.Creator
import com.histmersion.lint.{tolerated, LintRule}

object BackgroundJob:
  type Work = Work.T
  object Work extends Newtype[String, Pure]

  final case class Outcome(summary: Option[Outcome.Summary], error: Option[Problems] = None):
    def failed: Boolean = error.isDefined

  object Outcome:

    type Summary = Summary.T
    object Summary extends Newtype[String, Pure]

    def done(summary: Summary): Outcome = Outcome(Some(summary))
    def failed(why: Problems): Outcome = Outcome(None, Some(why))

    def of(r: Either[Problems, Summary]): Outcome = r.fold(failed, done)

  final class Slot(held: AtomicReference[Option[Work]] = AtomicReference[Option[Work]](None)):
    def isRunning: Boolean = held.get().isDefined
    def current: Option[Work] = held.get()
    private[BackgroundJob] def claim(what: Work): Boolean = held.compareAndSet(None, Some(what))
    private[BackgroundJob] def note(what: Work): Unit = held.set(Some(what))
    private[BackgroundJob] def free(): Unit = held.set(None)

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(LintRule.G60FromString, "pending G60 (problems built from cases, not text)")
  def busy(what: Work, current: Option[Work], code: Option[Api.Error.Code] = None): Api.Error =
    Api.Error(
      Problem.Unclassified(
        Legacy.Text(s"$what is already running (${current.fold("?")(_.value)}) — see `histmersion jobs`")
      ),
      code
    )

  def describe(e: Throwable): Problems = e match
    case _: InterruptedException => Problem.Run.Interrupted
    case r: Raised               => r.problems
    case _                       => ProblemLog.unexpected(e, Problem.Where("a background job"))

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def ending(out: Outcome, thrown: Option[JobStop], asked: Option[JobStop]): Either[JobStop, Outcome] =
    thrown match
      case Some(stop)         => Left(stop)
      case None if out.failed => asked.toLeft(out)
      case None               => Right(out)

  def amendDetail(ds: DataSource, id: Job.Id)(change: JobDetail => JobDetail)(using WritePermit): Unit =
    Transactor(ds)
      .read(JobRepo.get(id))
      .foreach(j => Transactor(ds).write(JobRepo.setDetail(id, change(j.detail.getOrElse(JobDetail.empty)))))

  def start(
      ds: DataSource,
      workers: Workers,
      kind: Job.Kind,
      detail: Option[JobDetail],
      slot: Slot,
      what: Work,
      busyCode: Option[Api.Error.Code] = None,
      pins: WorkCarrier = WorkCarrier.none,
      stops: Option[JobStops] = None
  )(
      body: (JobInfo, JobInfo.Progress => Unit) => WritePermit ?=> Outcome
  )(using WritePermit)(using Creator.New): Either[Api.Error, JobInfo] =
    if !slot.claim(Work("starting")) then Left(busy(what, slot.current, busyCode))
    else
      val job =
        try Transactor(ds).write(JobRepo.create(kind, None, None, detail = detail))
        catch
          case e: (Throwable @nowarn("id=E235")) =>
            slot.free()
            throw e
      Launch(ds, workers, job, kind, slot, what, busyCode, pins, stops, body).run(JobState.Queued)
      Right(job)

  private val EndingAttempts = 5
  private val EndingBackoffMs = 1000L

  final private class Launch(
      ds: DataSource,
      workers: Workers,
      job: JobInfo,
      kind: Job.Kind,
      slot: Slot,
      what: Work,
      busyCode: Option[Api.Error.Code],
      pins: WorkCarrier,
      stops: Option[JobStops],
      body: (JobInfo, JobInfo.Progress => Unit) => WritePermit ?=> Outcome
  ):
    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    private val id: Job.Id = Job.Id.assume(job.id.value)
    private val db = Transactor(ds)

    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    def run(from: JobState): Unit =
      slot.note(Work(s"job ${job.id}"))
      val work = pins.carryWork { () =>
        workers.unit {
          val last = AtomicReference[Option[JobInfo.Progress]](None)
          def report(text: JobInfo.Progress)(using WritePermit): Unit =
            last.set(Some(text))
            db.write(JobRepo.progress(id, JobRow.Progress(text.value)))
            stops.flatMap(_.requestedFor(id)).foreach(stop => throw JobStopped(stop))
          try
            val moved =
              db.write(
                JobRepo.transition(
                  id,
                  from,
                  JobState.Running,
                  last.get.orElse(Some(JobInfo.Progress("starting"))).map(p => JobRow.Progress(p.value))
                )
              )
            if moved.isEmpty then notStarted(from)
            else ran(last, report)
          catch
            // the database failed before the body ran, or while its end was recorded: logged, the slot freed below
            case NonFatal(e) => val _ = ProblemLog.unexpected(e, Problem.Where(s"job ${job.id} ($kind)"))
          finally slot.free()
        }
      }
      workers.detached(Quiescent.Name(s"$kind job ${job.id}"))(() => work())

    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    private def notStarted(from: JobState): Unit =
      val now =
        try db.read(JobRepo.get(id)).map(_.status)
        catch case NonFatal(_) => None
      scribe.warn(
        s"job ${job.id} ($kind) was not started: its row is ${now.fold("gone")(s => s"$s")}, not ${from.wire}"
      )

    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    @tolerated(LintRule.G60FromString, "pending G60 (problems built from cases, not text)")
    private def ran(last: AtomicReference[Option[JobInfo.Progress]], report: JobInfo.Progress => Unit)(using
        WritePermit
    ): Unit =
      val (out, thrown) =
        try (body(job, report), None)
        catch
          case s: JobStopped => (Outcome.failed(Problem.Run.Cancelled(Problem.Run.Actor.Person)), Some(s.stop))
          case e: InterruptedException => (Outcome.failed(describe(e)), None)
          case e: StackOverflowError   => (Outcome.failed(describe(e)), None)
          case NonFatal(e)             => (Outcome.failed(describe(e)), None)
      val asked = stops.flatMap(_.requestedFor(id))
      stops.foreach(_.answered(id))
      ending(out, thrown, asked) match
        case Right(o) =>
          o.error match
            case None =>
              recordEnding(JobState.Done)(
                db.write(
                  JobRepo.transition(id, JobState.Running, JobState.Done, o.summary.map(m => JobRow.Progress(m.value)))
                )
              )
            case Some(e) =>
              recordEnding(JobState.Failed)(
                db.write(
                  JobRepo.transition(
                    id,
                    JobState.Running,
                    JobState.Failed,
                    o.summary.map(m => JobRow.Progress(m.value)),
                    Some(e.toNonEmpty)
                  )
                )
              )
        case Left(JobStop.Pause) =>
          stops.foreach(_.pausedWith(id, () => resume()))
          recordEnding(JobState.Paused)(
            db.write(
              JobRepo.transition(
                id,
                JobState.Running,
                JobState.Paused,
                Some(JobRow.Progress(JobControlRules.stoppedLine(JobStop.Pause, last.get).value))
              )
            )
          )
        case Left(JobStop.Cancel) =>
          recordEnding(JobState.Cancelled)(
            db.write(
              JobRepo.transition(
                id,
                JobState.Running,
                JobState.Cancelled,
                Some(JobRow.Progress(JobControlRules.stoppedLine(JobStop.Cancel, last.get).value)),
                Some(Problem.Unclassified(Legacy.Text(JobControlRules.CancelledByPerson)).toNonEmpty)
              )
            )
          )

    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    private def recordEnding(as: JobState)(write: => Option[JobState]): Unit =
      @tailrec def attempt(left: Int): Unit =
        val tried =
          try Right(write)
          catch case NonFatal(e) => Left(e)
        tried match
          case Right(Some(_)) => ()
          case Right(None)    =>
            scribe.warn(s"job ${job.id} ($kind) ended ${as.wire}, but its row had moved on: left as it is")
          case Left(r: Raised) =>
            scribe.warn(s"job ${job.id} ($kind) ended ${as.wire}, which was not recorded: ${r.getMessage}")
          case Left(_) if left > 1 =>
            Thread.sleep(EndingBackoffMs)
            attempt(left - 1)
          case Left(e) =>
            val _ = ProblemLog.unexpected(
              e,
              Problem.Where(
                s"recording that job ${job.id} ($kind) ended ${as.wire}, after $EndingAttempts tries; the row stays " +
                  "as it was until the next start"
              )
            )
      attempt(EndingAttempts)

    private def resume(): Either[Problems, Unit] =
      if !slot.claim(Work("resuming")) then
        stops.foreach(_.pausedWith(id, () => resume()))
        Left(busy(what, slot.current, busyCode).problems)
      else
        run(JobState.Paused)
        Right(())
