package com.histmersion
package util.jobs

import api.jobs.{JobDetail, JobInfo}
import api.kernel.problem.Problem as WireProblem
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import kernel.Newtype
import kernel.boundary.text.Show.shown
import util.jobs.verified.Stage
import util.nonempty.NonEmptyVector

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import io.github.iltotore.iron.constraint.any.Pure

import scala.caps.SharedCapability
import scala.util.Try

final class JobsControllers(jobs: JobService, kinds: Job.Kinds[?]^) extends SharedCapability:
  def show(id: JobInfo.Id): Either[Problems, JobInfo] =
    jobs.findWritten(Job.Written.lifted(id.shown)).flatMap(JobsControllers.checked).map(JobsControllers.info)

  def control(id: JobInfo.Id, action: Job.Control.Action)(using
      granted: Granted.SettingsWrite
  ): Either[Problems, JobInfo] =
    val _ = granted
    jobs
      .findWritten(Job.Written.lifted(id.shown))
      .flatMap(JobsControllers.checked)
      .flatMap(kinds.control(_, action))
      .map(JobsControllers.info)

object JobsControllers:
  private def checked(job: Job): Either[Problems, Job] =
    if job.detail.forall(raw =>
        Try(readFromString[JobInfo.Ingest](raw.shown)).isSuccess ||
          Try(readFromString[JobDetail](raw.shown)(using detailCodec)).isSuccess
      )
    then Right(job)
    else Left(NonEmptyVector.one(Job.Problem.MalformedDetail(job.id)))

  def info(job: Job): JobInfo =
    val ingest = job.detail.flatMap(raw => Try(readFromString[JobInfo.Ingest](raw.shown)).toOption)
    JobInfo(
      id = JobInfo.Id.lift.carried(Wire.lifted(job.id.shown)),
      kind = JobInfo.Kind.lift.carried(Wire.lifted(job.kind.shown)),
      status = JobInfo.Status.lift.carried(Wire.lifted(stageWire(job.stage))),
      citekey = ingest.map(_.citekey),
      progress = job.progress.map(note => JobInfo.Progress.lift.carried(Wire.lifted(note.shown))),
      problems = job.problems.map(entries =>
        entries.map(entry =>
          WireProblem(
            group = WireProblem.Group.lift.carried(Wire.lifted(entry.group.shown)),
            `case` = WireProblem.Case.lift.carried(Wire.lifted(entry.`case`.shown)),
            text = WireProblem.Text.lift.carried(Wire.lifted(entry.text.shown))
          )
        )
      ),
      sha256 = job.output.sha256.map(JobInfo.Sha256.lift.carried(_)).orElse(ingest.map(_.sha256)),
      createdAt = JobInfo.CreatedAt.lift.carried(Wire.lifted(job.created.shown)),
      updatedAt = JobInfo.UpdatedAt.lift.carried(Wire.lifted(job.updated.shown)),
      acquireItem =
        ingest.flatMap(_.acquireItem).map(item => JobInfo.AcquireItem.lift.carried(Wire.lifted(item.shown))),
      detail = job.detail.flatMap(raw => Try(readFromString[JobDetail](raw.shown)(using detailCodec)).toOption)
    )

  private def detailCodec: KindlingsJsonValueCodec[JobDetail] = summon[KindlingsJsonValueCodec[JobDetail]]

  private def stageWire(stage: Stage): String = stage match
    case Stage.Queued    => "queued"
    case Stage.Running   => "running"
    case Stage.Paused    => "paused"
    case Stage.Done      => "done"
    case Stage.Failed    => "failed"
    case Stage.Cancelled => "cancelled"

  private type Wire = Wire.T
  private object Wire extends Newtype[String, Pure]:
    private[JobsControllers] def lifted(raw: String): Wire = carry(raw)
