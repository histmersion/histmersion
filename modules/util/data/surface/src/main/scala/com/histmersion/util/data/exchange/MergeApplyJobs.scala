package com.histmersion
package util.data.exchange

import api.data.exchange.Merge.Apply as WireApply
import api.jobs.{JobDetail, JobInfo}
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import kernel.Newtype
import kernel.boundary.faults.Faults
import kernel.boundary.text.Show.shown
import operations.grant.{Authorizer, Grant}
import operations.registry.Answers
import util.database.Writes
import util.jobs.{Job, MergeApplyRuns}
import util.jobs.verified.Stage
import util.nonempty.NonEmptyVector
import util.runtime.{Live, Serial, Signal}

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import io.github.iltotore.iron.constraint.any.Pure

import java.time.{Clock, Duration, Instant}
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.atomic.AtomicBoolean

import scala.caps.SharedCapability
import scala.util.Try

final class MergeApplyJobs(
    runs: MergeApplyRuns,
    service: MergeApply,
    bundles: BundleService,
    resolutions: MergeControllers,
    settings: Live[MergeSettings],
    waitForRequest: Live[Duration],
    authorizer: Authorizer,
    admission: Writes.Admission,
    answers: Answers,
    clock: Clock,
    info: Job -> JobInfo
) extends Job.Control:
  private val registering = Serial()
  private val waiting = LinkedBlockingQueue[MergeApplyJobs.Work]()
  private val stopped = AtomicBoolean(false)
  private val encoding = MergeEncoding.Historical(answers)

  def definition: Job.Kinds.Entry =
    Job.Kinds.Entry(MergeApplyRuns.kind, Job.Kinds.Name("Apply a merge"), Job.Kinds.Stoppable.No)
  def control(job: Job, action: Job.Control.Action): Either[Problems, Job] =
    Left(NonEmptyVector.one(Job.Control.Problem.Refused(job.id, action, Job.Control.Refusal.NotStoppable)))

  def start(
      asked: WireApply.Request,
      creator: Creator
  )(using granted: Granted.SettingsWrite, read: Granted.SettingsRead): Either[Problems, WireApply] =
    val principal = granted.principal
    val admitted = registering {
      if stopped.get() then Left(NonEmptyVector.one(MergeApplyRuns.Refused.Busy))
      else
        for
          digest <- Bundle.Digest.lift
            .parsed(asked.bundle)
            .left
            .map(_ => NonEmptyVector.one(MergeControllers.Refused.InvalidDigest))
          _ <- bundles.describe(digest)
          selected <- resolutions.resolved(asked.resolutions, asked.resolutionFile, asked.resolve, asked.editions)
          lease <- admission.lease()
          detail = WireApply.Detail(asked.bundle, asked.planHash, None)
          job <- runs.start(MergeApplyJobs.Encoded.detail(detail), creator)
        yield
          val result = Signal[Either[Problems, Job]]()
          val _ = waiting.add(MergeApplyJobs.Work(job, detail, selected, creator, principal, lease, result))
          (job, result)
    }
    admitted.flatMap { (job, result) =>
      result.await(waitForRequest.current).getOrElse(Right(job)).flatMap(status)
    }

  def status(id: JobInfo.Id)(using granted: Granted.SettingsRead): Either[Problems, WireApply] =
    val _ = granted
    runs.status(Job.Written.lift.carried(id)).flatMap(status)

  private def status(job: Job): Either[Problems, WireApply] =
    for
      detail <- job.detail
        .flatMap(value => Try(readFromString[JobDetail](value.shown)).toOption)
        .flatMap(_.mergeApply)
        .flatMap(value => Try(readFromString[WireApply.Detail](value.shown)).toOption)
        .toRight(NonEmptyVector.one(Job.Problem.MalformedDetail(job.id)))
      state =
        if Stage.same(one = job.stage, other = Stage.Running) || Stage.same(one = job.stage, other = Stage.Queued) then
          ApplyState.Running
        else if Stage.same(one = job.stage, other = Stage.Done) && detail.result.nonEmpty then ApplyState.Done
        else if job.problems.exists(_.contains(Job.Entry.interrupted)) then ApplyState.Interrupted
        else ApplyState.Failed
    yield WireApply(
      info(job).id,
      state match
        case ApplyState.Running     => WireApply.State.Running
        case ApplyState.Done        => WireApply.State.Done
        case ApplyState.Failed      => WireApply.State.Failed
        case ApplyState.Interrupted => WireApply.State.Interrupted,
      detail.bundle,
      detail.planHash,
      MergeApplyJobs.Number.elapsed(job, clock),
      detail.result,
      info(job).problems
    )

  def run(): Unit =
    try
      while true do
        val work = waiting.take()
        val job = work.job
        val detail = work.detail
        val resolutions = work.resolutions
        val creator = work.creator
        val principal = work.principal
        val lease = work.lease
        val result = Faults.last(lease(process(job, detail, resolutions, creator, principal)).flatten)(fault =>
          Left(NonEmptyVector.one(fault))
        )
        work.result.complete(result)
    finally
      registering {
        stopped.set(true)
        var next = Option(waiting.poll())
        while next.nonEmpty do
          next.foreach(work => work.result.complete(Left(NonEmptyVector.one(MergeApplyRuns.Refused.Busy))))
          next = Option(waiting.poll())
      }

  private def process(
      job: Job,
      original: WireApply.Detail,
      resolutions: Resolution,
      creator: Creator,
      principal: Principal
  ): Either[Problems, Job] =
    val result = Faults.last(
      authorizer
        .lend(Grant.SettingsWrite, principal) {
          authorizer
            .lend(Grant.SettingsRead, principal) {
              for
                digest <- Bundle.Digest.lift
                  .parsed(original.bundle)
                  .left
                  .map(_ => NonEmptyVector.one(MergeControllers.Refused.InvalidDigest))
                report <- bundles.download(digest)(input =>
                  service.applyFile(
                    input,
                    digest,
                    MergePlanner.Hash.lift.carried(original.planHash),
                    resolutions,
                    settings.current,
                    creator
                  )
                )
                applied <- encoding.applied(report)
              yield applied
            }
            .flatten
        }
        .flatten
    )(fault => Left(NonEmptyVector.one(fault)))
    val (detail, problems, summary) = result match
      case Right(applied) =>
        (WireApply.Detail(original.bundle, original.planHash, Some(applied)), None, None)
      case Left(problems) =>
        val entries = problems.map(problem =>
          val wire = answers.wire(problem)
          Job.Entry(
            Job.Entry.Group.lift.carried(wire.group),
            Job.Entry.Case.lift.carried(wire.`case`),
            Job.Entry.Text.lift.carried(wire.text)
          )
        )
        (original, Some(entries), Some(Job.Progress("merge apply failed")))
    runs.finish(job.id, MergeApplyJobs.Encoded.detail(detail), summary, problems, MergeApplyJobs.Encoded.output(detail))

object MergeApplyJobs:
  final private class Work(
      val job: Job,
      val detail: WireApply.Detail,
      val resolutions: Resolution,
      val creator: Creator,
      val principal: Principal,
      val lease: Writes.Lease,
      val result: Signal[Either[Problems, Job]]
  ) extends SharedCapability

  private object Encoded extends Newtype[String, Pure]:
    def output(value: WireApply.Detail): Job.Output = Job.Output(
      value.result.map(result => Job.Result.lift.carried(carry(writeToString(result)))),
      Some(Job.Digest.lift.carried(value.bundle))
    )
    def detail(value: WireApply.Detail): Job.Detail = Job.Detail.lift.carried(
      carry(
        writeToString(
          JobDetail(
            about = None,
            basemap = None,
            eventImport = None,
            eventRederive = None,
            events = None,
            init = None,
            mergeApply = Some(JobDetail.Raw.lift.carried(carry(writeToString(value)))),
            media = None,
            planHash = Some(JobDetail.Raw.lift.carried(value.planHash)),
            recheck = None,
            skippedPeriodCount = JobDetail.SkippedCount(0),
            skippedPeriods = Vector.empty,
            vacuum = None
          )
        )
      )
    )

  private object Number extends Newtype[Long, Pure]:
    def elapsed(job: Job, clock: Clock): WireApply.Elapsed =
      val created = Moment.instant(job.created)
      val ended =
        if Stage.same(one = job.stage, other = Stage.Running) then clock.instant() else Moment.instant(job.updated)
      WireApply.Elapsed.lift.carried(carry(Duration.between(created, ended).toMillis.max(0L)))

  private object Moment extends Newtype[Instant, Pure]:
    private[MergeApplyJobs] def instant(value: Job.Time): Instant = unwrap(lift.carried(value))
