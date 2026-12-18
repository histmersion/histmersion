package com.histmersion
package util.data.exchange

import api.data.exchange.{Bundle as WireBundle, Merge as WireMerge, MergeHistory as WireHistory}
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
    Job.Kinds.Entry(MergeApplyRuns.kind, Job.Kinds.Name("Merge another collection"), Job.Kinds.Stoppable.No)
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
          job <- runs.start(
            MergeApplyJobs.Encoded.detail(asked.planHash),
            MergeApplyJobs.Encoded.output(asked.bundle, None),
            creator
          )
        yield
          val result = Signal[Either[Problems, Job]]()
          val _ = waiting.add(
            MergeApplyJobs.Work(job, asked.bundle, asked.planHash, selected, creator, principal, lease, result)
          )
          (job, result)
    }
    admitted.flatMap { (job, result) =>
      result.await(waitForRequest.current).getOrElse(Right(job)).flatMap(status)
    }

  def status(id: JobInfo.Id)(using granted: Granted.SettingsRead): Either[Problems, WireApply] =
    val _ = granted
    runs.status(Job.Written.lift.carried(id)).flatMap(status)

  private def status(job: Job): Either[Problems, WireApply] =
    val malformed = NonEmptyVector.one(Job.Problem.MalformedDetail(job.id))
    for
      planHash <- job.detail
        .flatMap(value => Try(readFromString[JobDetail](value.shown)).toOption)
        .flatMap(_.planHash)
        .toRight(malformed)
      bundle <- job.output.sha256.toRight(malformed)
      result <- job.output.result.fold[Either[Problems, Option[WireHistory.Applied]]](Right(None))(value =>
        Try(readFromString[WireHistory.Applied](value.shown)).toOption.map(Some(_)).toRight(malformed)
      )
      state =
        if Stage.same(one = job.stage, other = Stage.Running) || Stage.same(one = job.stage, other = Stage.Queued) then
          ApplyState.Running
        else if Stage.same(one = job.stage, other = Stage.Done) && result.nonEmpty then ApplyState.Done
        else if job.problems.exists(_.contains(Job.Entry.interrupted)) then ApplyState.Interrupted
        else ApplyState.Failed
    yield WireApply(
      info(job).id,
      state match
        case ApplyState.Running     => WireApply.State.Running
        case ApplyState.Done        => WireApply.State.Done
        case ApplyState.Failed      => WireApply.State.Failed
        case ApplyState.Interrupted => WireApply.State.Interrupted,
      WireBundle.Digest.lift.carried(bundle),
      WireMerge.Hash.lift.carried(planHash),
      MergeApplyJobs.Number.elapsed(job, clock),
      result,
      info(job).problems
    )

  def run(): Unit =
    try
      while true do
        val work = waiting.take()
        val job = work.job
        val bundle = work.bundle
        val planHash = work.planHash
        val resolutions = work.resolutions
        val creator = work.creator
        val principal = work.principal
        val lease = work.lease
        val result = Faults.last(
          lease(process(job, bundle, planHash, resolutions, creator, principal)).flatten
        )(fault => Left(NonEmptyVector.one(fault)))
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
      bundle: WireBundle.Digest,
      planHash: WireMerge.Hash,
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
                  .parsed(bundle)
                  .left
                  .map(_ => NonEmptyVector.one(MergeControllers.Refused.InvalidDigest))
                report <- bundles.download(digest)(input =>
                  service.applyFile(
                    input,
                    digest,
                    MergePlanner.Hash.lift.carried(planHash),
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
    val (applied, problems, summary) = result match
      case Right(applied) => (Some(applied), None, None)
      case Left(problems) =>
        val entries = problems.map(problem =>
          val wire = answers.wire(problem)
          Job.Entry(
            Job.Entry.Group.lift.carried(wire.group),
            Job.Entry.Case.lift.carried(wire.`case`),
            Job.Entry.Text.lift.carried(wire.text)
          )
        )
        (None, Some(entries), Some(Job.Progress("merge apply failed")))
    runs.finish(
      job.id,
      MergeApplyJobs.Encoded.detail(planHash),
      summary,
      problems,
      MergeApplyJobs.Encoded.output(bundle, applied)
    )

object MergeApplyJobs:
  final private class Work(
      val job: Job,
      val bundle: WireBundle.Digest,
      val planHash: WireMerge.Hash,
      val resolutions: Resolution,
      val creator: Creator,
      val principal: Principal,
      val lease: Writes.Lease,
      val result: Signal[Either[Problems, Job]]
  ) extends SharedCapability

  private object Encoded extends Newtype[String, Pure]:
    def output(bundle: WireBundle.Digest, applied: Option[WireHistory.Applied]): Job.Output = Job.Output(
      applied.map(result => Job.Result.lift.carried(carry(writeToString(result)))),
      Some(Job.Digest.lift.carried(bundle))
    )
    def detail(planHash: WireMerge.Hash): Job.Detail = Job.Detail.lift.carried(
      carry(
        writeToString(
          JobDetail(
            about = None,
            basemap = None,
            eventImport = None,
            eventRederive = None,
            events = None,
            init = None,
            media = None,
            planHash = Some(JobDetail.Raw.lift.carried(planHash)),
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
