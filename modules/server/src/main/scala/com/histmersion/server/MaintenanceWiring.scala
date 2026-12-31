package com.histmersion
package server

import config.data.{BackupsConfig, MaintenanceConfig}
import config.library.LibraryConfig
import config.settings.Layers
import domain.automation.agents.RunSupervisor
import domain.kernel.problem.Problems
import domain.library.checks.Check
import server.data.Contributions
import util.data.backup.LiveRestore
import util.data.maintenance.{Maintenance, MaintenanceService, Relocation, StoredMaintenance, StoredRelocation}
import util.database.{Database, DatabaseSettings, QueryAccess, Writes}
import util.http.Http
import util.nonempty.NonEmptyVector
import util.ocr.ConverterRuntime
import util.process.{Processes, Run, Tool}
import util.runtime.{Graph, Hot, Live, Plan}
import util.settings.Setting
import util.storage.{Files, Key, Location, Root, StorageProblem}

import java.time.Clock

import scala.caps.SharedCapability

final class MaintenanceWiring(
    val settings: Live[Maintenance.Settings],
    val budget: Live[Check.Budget],
    val admission: Writes.Admission,
    factory: MaintenanceWiring.Factory
) extends SharedCapability:
  def service(owners: Maintenance.Owners, recovery: Maintenance.Recovery): MaintenanceService =
    factory(owners, recovery, None)

  def service(
      owners: Maintenance.Owners,
      recovery: Maintenance.Recovery,
      supervisor: Option[RunSupervisor]
  ): MaintenanceService = factory(owners, recovery, supervisor)

object MaintenanceWiring:
  def relocate(
      runtime: Option[ConverterRuntime],
      settings: BackupsConfig,
      mode: Relocation.Mode
  ): Either[Problems, Option[Relocation.Report]] =
    runtime.fold[Either[Problems, Option[Relocation.Report]]](Right(None)) { local =>
      Files.existing(Location.Install, local.home / Key("pg")) match
        case Left(problems) if problems.toVector.forall {
              case StorageProblem.Absent(_, _) => true
              case _                           => false
            } =>
          Right(None)
        case Left(problems) => Left(problems)
        case Right(files)   =>
          Run.Time
            .from(settings.settings.timeout)
            .left
            .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.backups.timeout-seconds"))))
            .flatMap { time =>
              val signer = Tool("codesign")
              val processes =
                Processes.launching(Map(signer -> Run.Limits(time, BackupsConfig.output, BackupsConfig.grace)))
              StoredRelocation(files, processes, signer, mode).relocate()
            }
    }

  trait Factory extends SharedCapability:
    def apply(
        owners: Maintenance.Owners,
        recovery: Maintenance.Recovery,
        supervisor: Option[RunSupervisor]
    ): MaintenanceService

  final case class Settings(maintenance: Live[Maintenance.Settings], budget: Live[Check.Budget])

  def nodes(graph: Graph[Layers, Http^{}])(using outbound: Http^): Either[Problems, Settings] =
    for
      settings <- graph
        .node[Maintenance.Settings](
          Plan.Name("maintenance.settings"),
          Vector.empty,
          Vector(Plan.Key("histmersion.maintenance"))
        )(building => MaintenanceConfig.settings(building.config.resolved).left.map(_ => malformed))(using
          Hot.Release.nothing,
          outbound
        )
        .map(hot => Live.of(graph, hot))
      budget <- graph
        .node[Check.Budget](
          Plan.Name("maintenance.reindex"),
          Vector.empty,
          Vector(Plan.Key("histmersion.limits.reindex-chars"))
        )(building => LibraryConfig.settings(building.config.resolved).map(_.reindexChars).left.map(_ => malformed))(
          using
          Hot.Release.nothing,
          outbound
        )
        .map(hot => Live.of(graph, hot))
    yield Settings(settings, budget)

  def live(
      configured: Settings,
      backups: BackupWiring^,
      database: Database,
      target: DatabaseSettings,
      access: QueryAccess,
      held: Database.Held,
      search: Option[String],
      clock: Clock
  ): MaintenanceWiring^ =
    val archives = LiveRestore(
      backups.settings,
      target,
      Root.searchPath(search),
      backups.fileChunks,
      BackupsConfig.restoreOutput,
      BackupsConfig.grace,
      clock
    )
    val registered = Contributions.registered.tables.map(_._2.name).toSet
    MaintenanceWiring(
      configured.maintenance,
      configured.budget,
      database.workers,
      new Factory:
        def apply(
            owners: Maintenance.Owners,
            recovery: Maintenance.Recovery,
            supervisor: Option[RunSupervisor]
        ): MaintenanceService =
          val stored = StoredMaintenance(database, access, archives, owners, recovery, registered, held, clock)
          val site = supervisor match
            case Some(active) => RunMaintenance(stored, active)
            case None         => stored
          MaintenanceService(
            site,
            backups.permit,
            registered
          )
    )

  private def malformed: Problems =
    NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.maintenance")))
