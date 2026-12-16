package com.histmersion
package domain.media.imports

import api.jobs.JobDetail
import kernel.Newtype
import kernel.boundary.text.Show.shown
import util.jobs.Job

import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
import io.github.iltotore.iron.constraint.any.Pure

final class ImportJobPresentation extends MediaJobRunner.Presentation:
  import ImportJobPresentation.Text
  def detail(request: MediaJobs.Request, report: Option[MediaJobs.Report]): Job.Detail =
    val target = request.query.target.fold("")(target => s" for ${target.word} ${target.key.shown}")
    val subject = s"${request.query.provider.shown}$target"
    val description = report.fold(subject)(report => s"$subject · ${progress(report).shown}")
    Job.Detail.lift.carried(
      Text.lifted(
        writeToString(
          JobDetail(
            about = None,
            basemap = None,
            eventImport = None,
            eventRederive = None,
            events = None,
            init = None,
            mergeApply = None,
            media = Some(JobDetail.Raw.lift.carried(Text.lifted(description))),
            planHash = None,
            recheck = None,
            skippedPeriodCount = JobDetail.SkippedCount(0),
            skippedPeriods = Vector.empty,
            vacuum = None
          )
        )
      )
    )

  def progress(report: MediaJobs.Report): Job.Progress =
    val asked = report.parts.map(_.found.asked.size).sum
    val written = report.parts.flatMap(_.written)
    val stored = written.flatMap(_.saved).size
    val linked = written.map(_.linked.size).sum
    val failed = report.parts.map(_.failed.size).sum
    Job.Progress.lift.carried(
      Text.lifted(
        s"$asked place(s)/event(s) asked · ${report.parts.size} batch(es) · $stored stored/refreshed · $linked linked · $failed failed"
      )
    )

  def failure: Job.Progress = Job.Progress("Picture import failed")

object ImportJobPresentation:
  private type Text = Text.T
  private object Text extends Newtype[String, Pure]:
    private[ImportJobPresentation] def lifted(text: String): Text = carry(text)
