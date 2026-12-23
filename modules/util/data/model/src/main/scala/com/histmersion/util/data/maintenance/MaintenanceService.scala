package com.histmersion
package util.data.maintenance

import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import util.data.backup.{Backup, Restore}
import util.database.Schema
import util.nonempty.NonEmptyVector

import java.time.Duration

import scala.caps.SharedCapability

trait MaintenanceService extends SharedCapability:
  def restore(file: Backup.File, force: Maintenance.Force, patience: Duration, creator: Creator)(using
      Granted.SettingsWrite
  ): Either[Problems, Maintenance.Restored]
  def prepareVacuum(tables: Vector[Schema.Table], analyze: Schema.Analyze, creator: Creator)(using
      Granted.SettingsWrite
  ): Either[Problems, Maintenance.Vacuum.Prepared^]
  def vacuum(tables: Vector[Schema.Table], analyze: Schema.Analyze, creator: Creator)(using
      Granted.SettingsWrite
  ): Either[Problems, Vector[Maintenance.Vacuumed]] =
    prepareVacuum(tables, analyze, creator).flatMap(_.run())
  def reindex(slice: Maintenance.Slice, creator: Creator)(using
      Granted.SettingsWrite
  ): Either[Problems, Maintenance.Reindexed]
  def status()(using Granted.SettingsRead): Option[Permit.Operation]

object MaintenanceService:
  def apply(site: Maintenance.Site, permit: Permit, registered: Set[Schema.Table]): MaintenanceService =
    Implementation(site, permit, registered)

  final private class Implementation(site: Maintenance.Site, permit: Permit, registered: Set[Schema.Table])
      extends MaintenanceService:
    def status()(using Granted.SettingsRead): Option[Permit.Operation] = permit.active

    def restore(file: Backup.File, force: Maintenance.Force, patience: Duration, creator: Creator)(using
        Granted.SettingsWrite
    ): Either[Problems, Maintenance.Restored] = permit(Permit.Operation.Restore) {
      def allowed(rows: Maintenance.Rows): Either[Problems, Unit] =
        if force == Maintenance.Force.Confirmed || Maintenance.Rows.empty(rows) then Right(())
        else Left(NonEmptyVector.one(Maintenance.Refused.Guarded(rows)))
      for
        prepared <- site.prepare(file)
        before <- site.guarded()
        _ <- allowed(before)
        restored <- site.exclusive(prepared, patience, creator) { (quiet, ready) =>
          for
            before <- quiet.guarded()
            _ <- allowed(before)
            result = ready.restore()
            recovered = quiet.renewed()
            warnings = quiet.reconcile()
            completed <- result.left.map(problems =>
              warnings.foldLeft(recovered.fold(problems.concat, _ => problems))(_.concat(_))
            )
            schema <- recovered.left.map(problems => warnings.foldLeft(problems)(_.concat(_)))
            after <- quiet.guarded()
          yield Maintenance.Restored(
            file = file,
            schemaVersion = schema,
            sourcesBefore = before,
            sourcesAfter = after,
            duration = completed.duration,
            warnings = completed.warnings.map(line => NonEmptyVector.one(Restore.Notice(line))) ++
              completed.replaced.map(name => NonEmptyVector.one(Restore.Kept(name))) ++ warnings
          )
        }
      yield restored
    }

    def prepareVacuum(tables: Vector[Schema.Table], analyze: Schema.Analyze, creator: Creator)(using
        Granted.SettingsWrite
    ): Either[Problems, Maintenance.Vacuum.Prepared^] =
      val _ = creator
      permit.reserve(Permit.Operation.Vacuum) match
        case Left(problems)  => Left(problems)
        case Right(reserved) =>
          var retained = false
          try
            val validated = for
              _ <- if tables.nonEmpty then Right(()) else Left(NonEmptyVector.one(Maintenance.Refused.EmptyTables))
              _ <- tables
                .find(table => !registered.contains(table))
                .map(table => NonEmptyVector.one(Maintenance.Refused.UnknownTable(table)))
                .toLeft(())
              available <- site.tables()
              _ <- tables
                .find(table => !available.contains(table))
                .map(table => NonEmptyVector.one(Maintenance.Refused.UnknownTable(table)))
                .toLeft(())
            yield ()
            validated match
              case Left(problems) => Left(problems)
              case Right(_)       =>
                retained = true
                Right(VacuumWork(site, reserved, tables.distinct, analyze))
          finally if !retained then reserved.cancel()

    def reindex(slice: Maintenance.Slice, creator: Creator)(using
        Granted.SettingsWrite
    ): Either[Problems, Maintenance.Reindexed] = permit(Permit.Operation.Reindex)(site.reindex(slice, creator))

  final class InMemory(site: Maintenance.Site, permit: Permit, registered: Set[Schema.Table])
      extends MaintenanceService:
    private val service = Implementation(site, permit, registered)
    def restore(file: Backup.File, force: Maintenance.Force, patience: Duration, creator: Creator)(using
        Granted.SettingsWrite
    ): Either[Problems, Maintenance.Restored] = service.restore(file, force, patience, creator)
    def prepareVacuum(tables: Vector[Schema.Table], analyze: Schema.Analyze, creator: Creator)(using
        Granted.SettingsWrite
    ): Either[Problems, Maintenance.Vacuum.Prepared^] = service.prepareVacuum(tables, analyze, creator)
    def reindex(slice: Maintenance.Slice, creator: Creator)(using
        Granted.SettingsWrite
    ): Either[Problems, Maintenance.Reindexed] = service.reindex(slice, creator)
    def status()(using Granted.SettingsRead): Option[Permit.Operation] = service.status()

  final private class VacuumWork(
      site: Maintenance.Site,
      reserved: Permit.Reserved,
      tables: Vector[Schema.Table],
      analyze: Schema.Analyze
  ) extends Maintenance.Vacuum.Prepared:
    def cancel(): Unit = reserved.cancel()
    def run(progress: Maintenance.Vacuum.Progress): Either[Problems, Vector[Maintenance.Vacuumed]] = reserved.run {
      tables.foldLeft[Either[Problems, Vector[Maintenance.Vacuumed]]](Right(Vector.empty)) { (prior, table) =>
        prior.flatMap(done =>
          site.vacuum(table, analyze).flatMap(measured => progress.completed(measured).map(_ => done :+ measured))
        )
      }
    }
