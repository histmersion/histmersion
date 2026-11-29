package com.histmersion
package domain.media
import com.histmersion.util.problem.{Legacy, Problem, Problems}

import com.histmersion.api.jobs.JobInfo
import com.histmersion.util.data.maintenance.WriteGate
import com.histmersion.api.jobs.JobKinds
import com.histmersion.util.jobs.{BackgroundJob, Job, JobStops, WorkCarrier}

import java.util.concurrent.atomic.AtomicReference
import javax.sql.DataSource
import com.histmersion.api.Api
import com.histmersion.api.media.ImportJobKinds
import com.histmersion.util.database.WritePermit
import com.histmersion.domain.Creator
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.Layer, "pending G7 (separate types per layer)")
final class MediaJobs(ds: DataSource, maintenance: WriteGate, pins: WorkCarrier, stops: JobStops):

  private val busy = AtomicReference[Option[BackgroundJob.Work]](None)

  private val jobSlot = BackgroundJob.Slot(busy)

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(LintRule.G60FromString, "pending G60 (problems built from cases, not text)")
  def exclusive[A](what: BackgroundJob.Work)(body: => Either[Api.Error, A]): Either[Api.Error, A] =
    if busy.compareAndSet(None, Some(what)) then
      try body
      finally busy.set(None)
    else
      Left(
        Api.Error(
          Problem.Unclassified(
            Legacy.Text(
              s"a media run is already going (${busy.get.fold("?")(_.value)}) — see `histmersion jobs`; try again when it ends"
            )
          )
        )
      )

  def guarded[A](what: WriteGate.OperationName)(work: WritePermit ?=> Either[Api.Error, A]): Either[Api.Error, A] =
    maintenance.guard(what)(work)

  def held: Boolean = maintenance.active

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def start(kind: Job.Kind, describe: JobKinds.Subject)(
      body: (JobInfo.Progress => Unit) => WritePermit ?=> Either[Problems, BackgroundJob.Outcome.Summary]
  )(using Creator.New): Either[Api.Error, JobInfo] =
    maintenance.guard(WriteGate.OperationName(kind.value)) {
      BackgroundJob.start(
        ds,
        maintenance.workers,
        kind,
        Some(ImportJobKinds.Media(Some(describe))),
        jobSlot,
        BackgroundJob.Work("a media run"),
        pins = pins,
        stops = Some(stops)
      )((_, progress) => BackgroundJob.Outcome.of(body(progress)))
    }
