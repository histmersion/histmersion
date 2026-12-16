package com.histmersion
package util.data.maintenance

import api.data.maintenance.Maintenance as WireMaintenance
import api.jobs.JobDetail
import api.kernel.Markdown
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import kernel.Newtype
import kernel.boundary.faults.Faults
import kernel.boundary.text.Show.shown
import operations.registry.Answers
import util.database.{Schema, Writes}
import util.jobs.{Job, JobService}
import util.jobs.verified.Stage
import util.nonempty.NonEmptyVector
import util.runtime.Serial

import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
import io.github.iltotore.iron.constraint.any.Pure
import io.scalaland.chimney.dsl.*

import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.atomic.AtomicBoolean

import scala.caps.SharedCapability

final class VacuumJobs(service: MaintenanceService, jobs: JobService, admission: Writes.Admission, answers: Answers)
    extends Job.Control:
  private val registering = Serial()
  private val waiting = LinkedBlockingQueue[VacuumJobs.Work]()
  private val stopped = AtomicBoolean(false)

  def definition: Job.Kinds.Entry =
    Job.Kinds.Entry(Job.Kind("vacuum"), Job.Kinds.Name("Clean up the database"), Job.Kinds.Stoppable.No)

  def control(job: Job, action: Job.Control.Action): Either[Problems, Job] =
    Left(NonEmptyVector.one(Job.Control.Problem.Refused(job.id, action, Job.Control.Refusal.NotStoppable)))

  def start(input: WireMaintenance.Vacuum, defaults: Vector[Schema.Table], creator: Creator)(using
      Granted.SettingsWrite
  ): Either[Problems, Job] = registering {
    if stopped.get() then Left(NonEmptyVector.one(Maintenance.Refused.Stopped))
    else
      admission.lease() match
        case Left(problems) => Left(problems)
        case Right(lease)   =>
          val tables = Maintenance.Selection.tables(
            input.tables.toVector.flatten.map(Maintenance.Selection.lift.carried(_)),
            defaults
          )
          val analyze = if input.analyze.contains(JobDetail.Vacuum.Analyze(literal = true)) then Schema.Analyze.Refresh
          else Schema.Analyze.Keep
          service.prepareVacuum(tables, analyze, creator) match
            case Left(problems)  => Left(problems)
            case Right(prepared) =>
              var retained = false
              try
                val plan = JobDetail.Vacuum(
                  input.analyze.getOrElse(JobDetail.Vacuum.Analyze(literal = false)),
                  tables.map(JobDetail.Vacuum.Table.lift.carried(_))
                )
                val detail = JobDetail(
                  about = None,
                  basemap = None,
                  eventImport = None,
                  eventRederive = None,
                  events = None,
                  init = None,
                  mergeApply = None,
                  media = None,
                  planHash = None,
                  recheck = None,
                  skippedPeriodCount = JobDetail.SkippedCount(0),
                  skippedPeriods = Vector.empty,
                  vacuum = Some(plan)
                )
                jobs.create(definition.kind, creator, Some(VacuumJobs.Encoded.detail(detail))).map { job =>
                  val _ = waiting.add(VacuumJobs.Work(job, prepared, lease))
                  retained = true
                  job
                }
              finally if !retained then prepared.cancel()
  }

  def run(): Unit =
    try
      while true do
        val work = waiting.take()
        val job = work.job
        val prepared = work.prepared
        try
          val _ = work.lease(process(job, prepared)).flatten
        finally prepared.cancel()
    finally
      registering {
        stopped.set(true)
        var next = Option(waiting.poll())
        while next.nonEmpty do
          next.foreach(_.prepared.cancel())
          next = Option(waiting.poll())
      }

  private def process(job: Job, prepared: Maintenance.Vacuum.Prepared): Either[Problems, Job] =
    jobs.transition(job.id, expected = Stage.Queued, to = Stage.Running).flatMap { _ =>
      val progress = new Maintenance.Vacuum.Progress:
        def completed(table: Maintenance.Vacuumed): Either[Problems, Unit] =
          jobs
            .progress(
              job.id,
              Job.Progress.lift.carried(
                WireMaintenance
                  .vacuumLine(table.into[WireMaintenance.Vacuumed].withFieldRenamed(_.duration, _.durationMs).transform)
              )
            )
            .map(_ => ())
      val result = Faults.last(prepared.run(progress))(fault => Left(NonEmptyVector.one(fault)))
      result match
        case Left(problems) =>
          jobs.failed(
            job.id,
            Job.Progress("vacuum failed"),
            problems.map(problem =>
              val rendered = answers.wire(problem)
              Job.Entry(
                Job.Entry.Group.lift.carried(rendered.group),
                Job.Entry.Case.lift.carried(rendered.`case`),
                Job.Entry.Text.lift.carried(rendered.text)
              )
            )
          )
        case Right(measured) =>
          val shown = measured.map(value =>
            WireMaintenance
              .vacuumLine(value.into[WireMaintenance.Vacuumed].withFieldRenamed(_.duration, _.durationMs).transform)
              .shown
          )
          jobs.done(job.id, Job.Progress.lift.carried(Markdown.lines(Vector(shown.mkString("; ")))))
    }

object VacuumJobs:
  final private class Work(val job: Job, val prepared: Maintenance.Vacuum.Prepared, val lease: Writes.Lease)
      extends SharedCapability

  private object Encoded extends Newtype[String, Pure]:
    def detail(value: JobDetail): Job.Detail = Job.Detail.lift.carried(carry(writeToString(value)))
