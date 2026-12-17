package com.histmersion
package domain.library.acquisition

import api.jobs.{JobDetail, JobInfo}
import api.library.acquisition.{Candidate as WireCandidate, Discovered, Rechecked, Worklist as WireWorklist}
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import kernel.Newtype
import util.jobs.Job
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

import java.time.Clock

import scala.caps.SharedCapability

final class RecheckControllers(rechecking: Rechecking, clock: Clock, info: Job -> JobInfo) extends SharedCapability:
  def recover(): Either[Problems, Job.Count] = rechecking.recover { document =>
    (for
      detail <- Rechecked.Document.read(Rechecked.Document.lift.carried(document))
      count <- JobDetail.RecheckJob.UpTo.count(detail.recheck.upTo)
      since <- Worklist.Time.parsed(Worklist.Time.Written.lift.carried(detail.recheck.since))
    yield Recheck.Checkpoint(
      if detail.recheck.all == JobDetail.RecheckJob.All(literal = true) then Recheck.Scope.All else Recheck.Scope.Due,
      Recheck.Count.lift.carried(count),
      since
    )).toRight(NonEmptyVector.one(Rechecking.Problem.Unreadable))
  }

  def run(input: Rechecked.Asked, creator: Creator)(using Granted.LibraryWrite): Either[Problems, Rechecked] =
    val asked = Recheck.Asked(
      mode =
        if input.dryRun.contains(Rechecked.DryRun(literal = true)) then Recheck.Mode.DryRun else Recheck.Mode.Apply,
      scope = if input.all.contains(Rechecked.All(literal = true)) then Recheck.Scope.All else Recheck.Scope.Due,
      item = input.id.map(Worklist.Id.lift.carried(_)),
      limit = input.limit.map(Recheck.Count.lift.carried(_))
    )
    val planDetail = Rechecked.Detail(
      JobDetail.RecheckJob(
        all = if asked.scope == Recheck.Scope.All then JobDetail.RecheckJob.All(literal = true)
        else JobDetail.RecheckJob.All(literal = false),
        upTo = JobDetail.RecheckJob.UpTo(0L),
        since = JobDetail.RecheckJob.Since.lift.carried(RecheckControllers.Stamp.of(clock)),
        by = input.by.map(JobDetail.RecheckJob.By.lift.carried(_)).getOrElse(JobDetail.RecheckJob.By("person")),
        resumes = None
      )
    )
    rechecking
      .run(
        asked,
        creator,
        count =>
          Job.Detail.lift.carried(
            Rechecked.Document.of(
              planDetail
                .modify(_.recheck.upTo)
                .setTo(
                  JobDetail.RecheckJob.UpTo.counted(JobDetail.RecheckJob.UpTo.Count.lift.carried(count))
                )
            )
          )
      )
      .map { report =>
        Rechecked(
          dryRun = if report.mode == Recheck.Mode.DryRun then Rechecked.DryRun(literal = true)
          else Rechecked.DryRun(literal = false),
          open = WireCandidate.Count.lift.carried(report.plan.open),
          withDoi = WireCandidate.Count.lift.carried(report.plan.withDoi),
          due = WireCandidate.Count.lift.carried(report.plan.due),
          allowance = WireCandidate.Count.lift.carried(report.plan.allowance),
          closed = WireCandidate.Count.lift.carried(report.closed),
          fetched = WireCandidate.Count.lift.carried(report.fetched),
          noCopy = WireCandidate.Count.lift.carried(report.noCopy),
          failed = WireCandidate.Count.lift.carried(report.failed),
          rows = report.rows.map(row =>
            Rechecked.Row(
              WireWorklist.Id.lift.carried(row.item),
              row.doi.map(WireCandidate.Doi.lift.carried(_)),
              WireWorklist.Label.lift.carried(row.action),
              WireWorklist.Label.lift.carried(row.detail),
              row.citekey.map(Discovered.Citekey.lift.carried(_))
            )
          ),
          note = None,
          job = report.job.map(info)
        )
      }

object RecheckControllers:
  private object Stamp extends Newtype[String, Pure]:
    def of(clock: Clock): T = carry(clock.instant().toString)
