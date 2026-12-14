package com.histmersion
package util.data.maintenance

import api.data.maintenance.Maintenance as WireMaintenance
import api.jobs.JobInfo
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import operations.registry.Answers
import util.data.backup.Backup
import util.jobs.Job
import util.nonempty.NonEmptyVector
import util.runtime.Live

import io.scalaland.chimney.dsl.*

import scala.caps.SharedCapability

final class MaintenanceControllers(
    service: MaintenanceService,
    vacuumJobs: VacuumJobs,
    backups: Live[Backup.Settings],
    settings: Live[Maintenance.Settings],
    answers: Answers,
    renderJob: Job -> JobInfo
) extends SharedCapability:
  private def creator: Creator = Creator.Manual(Creator.Part.Unrecorded)

  def restore(input: WireMaintenance.Restore)(using Granted.SettingsWrite): Either[Problems, WireMaintenance.Restored] =
    for
      file <- Backup.File
        .from(Backup.Raw.lift.carried(input.file))
        .left
        .map(_ => NonEmptyVector.one(Backup.Refused.InvalidFile))
      restored <- service.restore(
        file,
        if input.force.contains(WireMaintenance.Force(literal = true)) then Maintenance.Force.Confirmed
        else Maintenance.Force.Required,
        backups.current.drain,
        creator
      )
    yield restored
      .into[WireMaintenance.Restored]
      .withFieldRenamed(_.duration, _.durationMs)
      .withFieldComputed(
        _.warnings,
        value => value.warnings.flatMap(_.toVector).map(problem => answers.wire(problem).text)
      )
      .transform

  def vacuum(input: WireMaintenance.Vacuum)(using Granted.SettingsWrite): Either[Problems, JobInfo] =
    vacuumJobs.start(input, settings.current.tables, creator).map(renderJob)

  def reindex(after: Option[WireMaintenance.After], limit: Option[WireMaintenance.Limit])(using
      Granted.SettingsWrite
  ): Either[Problems, WireMaintenance.Reindexed] =
    service
      .reindex(
        Maintenance.Slice(after.map(Maintenance.After.lift.carried(_)), limit.map(Maintenance.Limit.lift.carried(_))),
        creator
      )
      .map(_.transformInto[WireMaintenance.Reindexed])

  def status()(using Granted.SettingsRead): Either[Problems, WireMaintenance.Status] =
    Right(WireMaintenance.Status(service.status().map(_.transformInto[WireMaintenance.Operation])))
