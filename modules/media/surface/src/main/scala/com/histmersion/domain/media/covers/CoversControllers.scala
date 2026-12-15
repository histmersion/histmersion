package com.histmersion
package domain.media.covers

import api.jobs.JobInfo
import api.media.covers.MediaCovers
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import domain.media.assets.Asset
import domain.media.imports.MediaJobRunner
import util.jobs.Job
import util.nonempty.NonEmptyVector

import java.util.concurrent.atomic.AtomicReference

import scala.caps.SharedCapability

final class CoversControllers(
    workers: CoversControllers.Workers^,
    runner: MediaJobRunner^,
    reports: CoverReports,
    present: Job -> JobInfo
) extends SharedCapability:
  private def prepared(input: MediaCovers.Request, creator: Creator, job: Boolean): Either[Problems, CoverRun.Request] =
    val only =
      input.citekey.map(Asset.Source.lift.carried(_)).map(Asset.Source.trimmed).filterNot(_ == Asset.Source(""))
    val preview = input.dryRun.getOrElse(MediaCovers.Flag(literal = true)) == MediaCovers.Flag(literal = true)
    if job && preview then Left(NonEmptyVector.one(CoversControllers.Problem.DryJob))
    else if !job && !preview && only.isEmpty then Left(NonEmptyVector.one(CoversControllers.Problem.BulkApply))
    else
      Right(
        CoverRun.Request(
          CoverCandidates.Query(
            only,
            if input.refresh.contains(MediaCovers.Flag(literal = true)) then CoverCandidates.Refresh.Refresh
            else CoverCandidates.Refresh.Reuse,
            CoverCandidates.Limit.lift.carried(MediaCovers.Limit.bounded(input.limit))
          ),
          if preview then OpenLibraryService.Mode.Preview else OpenLibraryService.Mode.Apply,
          covers = if input.covers.contains(MediaCovers.Flag(literal = false)) then CoverRun.Include.No
          else CoverRun.Include.Yes,
          illustrations = if input.illustrations.contains(MediaCovers.Flag(literal = false)) then CoverRun.Include.No
          else CoverRun.Include.Yes,
          input.isbn.map(CoverChoice.Isbn.lift.carried(_)),
          creator,
          CoverRun.Providers(
            calibre = if input.calibre.contains(MediaCovers.Flag(literal = false)) then CoverRun.Include.No
            else CoverRun.Include.Yes,
            openLibrary = if input.openLibrary.contains(MediaCovers.Flag(literal = false)) then CoverRun.Include.No
            else CoverRun.Include.Yes
          )
        )
      )

  def run(input: MediaCovers.Request, creator: Creator)(using
      Granted.MediaWrite
  ): Either[Problems, MediaCovers.Report] =
    prepared(input, creator, job = false).flatMap { request =>
      val control = new CoverRun.Control:
        def stop: Option[CoverRun.Stop] = None
        def progress(report: CoverRun.Report): Either[Problems, Unit] = Right(())
      runner.exclusive(workers.retained.run(request, control)).flatMap {
        case CoverRun.Outcome.Finished(report)                          => Right(reports.report(request, report))
        case CoverRun.Outcome.Paused(_) | CoverRun.Outcome.Cancelled(_) =>
          Left(NonEmptyVector.one(CoversControllers.Problem.Stopped))
      }
    }

  def start(input: MediaCovers.Request, creator: Creator)(using Granted.MediaWrite): Either[Problems, JobInfo] =
    prepared(input, creator, job = true).flatMap { request =>
      runner.startCovers(creator, Pending(request, workers.retained)).map(present)
    }

  final private class Pending(request: CoverRun.Request, retained: CoverRun^) extends MediaJobRunner.Work:
    private val cursor = AtomicReference(Option.empty[CoverRun.Cursor])
    def detail: Job.Detail = reports.detail(request, CoverRun.Report(Vector.empty))
    def failure: Job.Progress = Job.Progress("Source pictures failed")
    def execute(control: MediaJobRunner.Steering)(using Granted.MediaWrite): Either[Problems, MediaJobRunner.Result] =
      val steering = new CoverRun.Control:
        def stop: Option[CoverRun.Stop] = control.stop.map {
          case Job.Stop.Pause  => CoverRun.Stop.Pause
          case Job.Stop.Cancel => CoverRun.Stop.Cancel
        }
        def progress(report: CoverRun.Report): Either[Problems, Unit] =
          control.progress(reports.progress(request, report))
      val result = cursor.get() match
        case None        => retained.run(request, steering)
        case Some(saved) => retained.resume(saved, steering)
      result.map {
        case CoverRun.Outcome.Finished(report) =>
          MediaJobRunner.Result.Finished(reports.detail(request, report), reports.progress(request, report))
        case CoverRun.Outcome.Cancelled(report) =>
          MediaJobRunner.Result.Cancelled(reports.detail(request, report), reports.progress(request, report))
        case CoverRun.Outcome.Paused(saved) =>
          cursor.set(Some(saved))
          MediaJobRunner.Result.Paused(reports.detail(request, saved.report), reports.progress(request, saved.report))
      }

object CoversControllers:
  trait Workers extends SharedCapability:
    def retained: CoverRun^

  enum Problem extends KernelProblem derives CanEqual:
    case DryJob, BulkApply, Stopped
    def outcome: Outcome = this match
      case DryJob | BulkApply => Outcome.Usage
      case Stopped            => Outcome.Fault
