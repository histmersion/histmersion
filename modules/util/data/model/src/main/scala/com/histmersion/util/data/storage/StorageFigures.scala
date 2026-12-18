package com.histmersion
package util.data.storage

import domain.kernel.grant.Granted
import util.data.backup.{Backup, BackupService}
import util.data.diagnostics.DiagnosticsService
import util.runtime.Live

import java.time.Clock

final class StorageFigures(
    files: StorageReports,
    diagnostics: DiagnosticsService,
    backups: BackupService,
    settings: Live[StorageFigures.Settings],
    clock: Clock
) extends StorageReports:
  def read()(using Granted.SettingsRead): StorageReport =
    val chosen = settings.current
    val measured = files.read()
    val database = diagnostics.database()
    val tables = diagnostics.largest(chosen.tables)
    val listed = backups.list()
    StorageReport(
      entries = measured.entries,
      volumes = measured.volumes,
      problems = measured.problems ++
        database.left.toOption.map(StorageReport.Problem.Database(_)) ++
        tables.left.toOption.map(StorageReport.Problem.Tables(_)) ++
        listed.left.toOption.map(StorageReport.Problem.Listing(_)),
      database = database.toOption,
      tables = tables.getOrElse(Vector.empty),
      backups = listed.toOption.map(found => StorageReport.Backups.of(found, chosen.keep)),
      measured = StorageReport.Measured.since(measured.measured.at, clock)
    )

object StorageFigures:
  final case class Settings(tables: DiagnosticsService.Limit, keep: Backup.Keep) derives CanEqual
