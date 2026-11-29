package com.histmersion
package server.instance
import com.histmersion.util.json.RawJson.*
import com.histmersion.util.json.Cursor
import com.histmersion.util.problem.{Legacy, Problem}
import com.histmersion.util.problem.Text.sentence

import com.histmersion.api.Write
import com.histmersion.util.database.{Db, Migrate, WritePermit}
import com.histmersion.domain.library.search.QueryAccess
import com.histmersion.server.Deps
import com.histmersion.util.data.backup.{BackupJobs, BackupService, PreparedBackup}
import com.histmersion.util.data.maintenance.{CacheEvent, CacheName, MaintenanceSite, MaintenanceSlice}
import com.histmersion.util.data.maintenance.VacuumJobs

import java.time.Instant
import com.histmersion.api.backup.{Backup, RestoreRequest, RestoreResult}
import com.histmersion.api.jobs.JobInfo
import com.histmersion.api.maintenance.ReindexResult
import com.histmersion.api.Api
import com.histmersion.api.maintenance.Vacuum
import com.histmersion.util.data.maintenance.MaintenanceTask
import com.histmersion.util.data.maintenance.WriteGate
import com.histmersion.util.storage.Store
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.domain.Creator
import com.histmersion.lint.{tolerated, LintRule}

final class MaintenanceControllers(
    deps: Deps,
    backups: BackupService,
    restoredCaches: Map[CacheName, () => Unit]
):
  private val ds = deps.ds
  private def cfg = deps.cfg
  private val maintenance = deps.maintenance
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private val backupJobs =
    BackupJobs(backups, deps.cfg.backups.requestWaitSeconds.value, deps.pins, deps.maintenance.workers)
  @tolerated(
    LintRule.G44Conversion,
    "pending G44 (a controller hands the wire value to the domain's parse, not .value)"
  )
  private val vacuumJobs =
    VacuumJobs(ds, deps.maintenance, Deps.data, () => cfg.maintenance.tables.map(t => Vacuum.Table(t.value)), deps.pins)

  def backup(): Either[Api.Error, Backup.Status] =
    maintenance.guard(WriteGate.OperationName("backup"))(backupJobs.start(Instant.now(deps.clock)))

  def vacuum(in: Vacuum.Request)(using Creator.New): Either[Api.Error, JobInfo] = vacuumJobs.start(in)

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(
    LintRule.G44Conversion,
    "pending G44 (a controller hands the wire value to the domain's parse, not .value)"
  )
  @tolerated(LintRule.G60FromString, "pending G60 (problems built from cases, not text)")
  def reindex(after: Option[MaintenanceControllers.Cursor], limit: Option[PageSize]): Either[Api.Error, ReindexResult] =
    maintenance.guard(WriteGate.OperationName("reindex")):
      Deps.data
        .task(MaintenanceTask.Name("reindex"))
        .toRight(Api.Error(Problem.Unclassified(Legacy.Text("no reindex is registered"))))
        .map(
          _.run(
            MaintenanceSlice(
              after.map(_.value.trim).filter(_.nonEmpty).map(MaintenanceSlice.After(_)),
              limit.filter(_.value > 0).map(l => MaintenanceSlice.Limit(l.value))
            ),
            MaintenanceSite(ds, cfg)
          )
        )

  @tolerated(LintRule.G60FromString, "pending G60 (problems built from cases, not text)")
  def housekeepingBlock: Option[Problem] =
    if maintenance.active then Some(Problem.Unclassified(Legacy.Text("a restore holds the maintenance lock")))
    else if backupJobs.running then Some(Problem.Unclassified(Legacy.Text("a backup is still running")))
    else if vacuumJobs.isRunning then Some(Problem.Unclassified(Legacy.Text("a vacuum is still running")))
    else None

  @tolerated(
    LintRule.G44Conversion,
    "pending G44 (a controller hands the wire value to the domain's parse, not .value)"
  )
  @tolerated(LintRule.G60FromString, "pending G60 (problems built from cases, not text)")
  def backupStatus: Either[Api.Error, Backup.Status] =
    backupJobs.status.toRight(
      Api.Error(
        Problem.Unclassified(Legacy.Text("no backup has run since the server started")),
        Some(Api.Error.Code(Write.CodeNotFound))
      )
    )

  def backupList: Either[Api.Error, List[Backup.Info]] = backups.list

  @tolerated(
    LintRule.G44Conversion,
    "pending G44 (a controller hands the wire value to the domain's parse, not .value)"
  )
  def backupFile(file: MaintenanceControllers.BackupFileName): Either[Api.Error, java.io.File] =
    backups.archive(PreparedBackup.File(file.value))

  def restore(req: RestoreRequest)(using Creator.New): Either[Api.Error, RestoreResult] =
    maintenance.exclusively(
      WriteGate.OperationName("restore"),
      cfg.backups.restoreDrainSeconds.duration,
      refusedNow(req)
    )(quiet ?=> restoreNow(req, quiet))

  @tolerated(
    LintRule.G44Conversion,
    "pending G44 (a controller hands the wire value to the domain's parse, not .value)"
  )
  @tolerated(LintRule.G60FromString, "pending G60 (problems built from cases, not text)")
  private def refusedNow(req: RestoreRequest): Option[Api.Error] =
    if backupJobs.running then
      Some(
        Api.Error(
          Problem.Unclassified(Legacy.Text("a backup is still running — wait for `histmersion backup` to finish")),
          Some(Api.Error.Code(Backup.CodeMaintenance))
        )
      )
    else if vacuumJobs.isRunning then
      Some(
        Api.Error(
          Problem.Unclassified(
            Legacy.Text("a vacuum is still running — wait for its job (`histmersion jobs`) to finish")
          ),
          Some(Api.Error.Code(Backup.CodeMaintenance))
        )
      )
    else forced(req).left.toOption

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(
    LintRule.G44Conversion,
    "pending G44 (a controller hands the wire value to the domain's parse, not .value)"
  )
  private def forced(req: RestoreRequest): Either[Api.Error, (Store.Key, RowCount)] =
    val before = backups.guardedRows
    for
      archive <- backups.resolve(PreparedBackup.File(req.file.value))
      _ <- if req.force.force || before.value == 0 then Right(()) else Left(backups.refusal(before))
    yield (archive, before)

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(
    LintRule.G44Conversion,
    "pending G44 (a controller hands the wire value to the domain's parse, not .value)"
  )
  @tolerated(LintRule.G60FromString, "pending G60 (problems built from cases, not text)")
  private def restoreNow(req: RestoreRequest, quiet: WriteGate.Quiet)(using
      WritePermit
  )(using Creator.New): Either[Api.Error, RestoreResult] =
    for
      (archive, before) <- forced(req)
      r <- backups.restore(archive)
      _ = { Db.evict(ds); Db.evict(deps.queryDs) }
      _ <- scala.util
        .Try(Migrate.run(ds))
        .toEither
        .left
        .map(e =>
          Api.Error(
            Problem.Unclassified(Legacy.Text(s"restored ${req.file}, but migrating it failed: ${e.getMessage}"))
          )
        )
      _ = Db.ensureDatabaseSettings(ds)
      role = QueryAccess
        .provision(ds, cfg.query)
        .left
        .toOption
        .map(m => s"the read-only role '${cfg.query.user}' was not re-provisioned: ${m.sentence}")
        .toList
      _ = { Db.evict(ds); Db.evict(deps.queryDs) }
      _ = clearOnRestore()
      v <- Migrate
        .validate(ds)
        .left
        .map(m =>
          Api.Error(
            Problem.Unclassified(Legacy.Text(s"restored ${req.file}, but the schema does not validate: ${m.sentence}"))
          )
        )
      reconciled = quiet.reconcile().map(p => s"not reconciled with the restored database: ${p.sentence}")
      fenced = quiet.restless.map((name, busy) =>
        s"$name was still at work ($busy) and is fenced off: it writes nothing more, and its unfinished rows of the " +
          "restored database are marked interrupted"
      )
    yield RestoreResult(
      req.file,
      RestoreResult.SchemaVersion(v.value),
      RestoreResult.SourcesBefore(before.value),
      RestoreResult.SourcesAfter(backups.guardedRows.value),
      RestoreResult.DurationMs(r._1.value),
      r._2.map(n => RestoreResult.Warnings(n.value)) ++ (role ++ reconciled ++ fenced).map(RestoreResult.Warnings(_))
    )

  private def clearOnRestore(): Unit =
    Deps.data.caches
      .filter(_.staleAfter.contains(CacheEvent.Restored))
      .foreach(c => restoredCaches.get(c.name).foreach(_()))

object MaintenanceControllers:
  type BackupFileName = BackupFileName.T
  object BackupFileName extends Newtype[String, Pure]
  type Cursor = Cursor.T
  object Cursor extends Newtype[String, Pure]
