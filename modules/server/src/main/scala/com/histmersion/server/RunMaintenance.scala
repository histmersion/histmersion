package com.histmersion
package server

import domain.automation.agents.RunSupervisor
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import util.data.backup.{Backup, Restore}
import util.data.maintenance.Maintenance
import util.database.Schema

import java.time.Duration

final class RunMaintenance(site: Maintenance.Site, supervisor: RunSupervisor) extends Maintenance.Site:
  def prepare(file: Backup.File): Either[Problems, Restore.Prepared^] = site.prepare(file)
  def guarded(): Either[Problems, Maintenance.Rows] = site.guarded()
  def exclusive[A](prepared: Restore.Prepared^, patience: Duration, creator: Creator)(
      work: (Maintenance.Quiet^, Restore.Prepared^) -> Either[Problems, A]
  )(using Granted.SettingsWrite): Either[Problems, A] =
    supervisor.quiesced(site.exclusive(prepared, patience, creator)(work))
  def tables(): Either[Problems, Set[Schema.Table]] = site.tables()
  def vacuum(table: Schema.Table, analyze: Schema.Analyze): Either[Problems, Maintenance.Vacuumed] =
    site.vacuum(table, analyze)
  def reindex(slice: Maintenance.Slice, creator: Creator)(using
      Granted.SettingsWrite
  ): Either[Problems, Maintenance.Reindexed] = site.reindex(slice, creator)
