package com.histmersion
package server

import config.data.BackupsConfig
import config.settings.Layers
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import kernel.boundary.config.NewtypeConfig.given
import server.data.Contributions
import util.data.backup.{Backup, BackupJobs, BackupService, LiveArchives}
import util.data.exchange.MergeApply
import util.data.maintenance.Permit
import util.database.DatabaseSettings
import util.http.Http
import util.nonempty.NonEmptyVector
import util.runtime.{Graph, Hot, Live, Plan, Response}
import util.settings.Setting
import util.storage.{Files, Root}

import hearth.kindlings.sconfigderivation.ConfigReader

import java.time.Clock

import scala.caps.SharedCapability

final class BackupWiring(
    val service: BackupService,
    val jobs: BackupJobs,
    val settings: Live[Backup.Settings],
    val chunks: Live[Response.ChunkSize],
    val fileChunks: Live[Files.Count],
    val permit: Permit,
    val beforeMerge: MergeApply.Backups
) extends SharedCapability

object BackupWiring:
  def nodes(graph: Graph[Layers, Http^{}], defaults: Option[BackupsConfig.Defaults] = None)(using
      outbound: Http^
  ): Either[Problems, Settings] =
    for
      settings <- graph
        .node[Backup.Settings](Plan.Name("backup.settings"), Vector.empty, Vector(Plan.Key("histmersion.backups")))(
          building => BackupsConfig.read(building.config.resolved).map(_.configured(defaults)).left.map(_ => malformed)
        )(using Hot.Release.nothing, outbound)
        .map(hot => Live.of(graph, hot))
      chunk <- graph
        .node[Chunks](
          Plan.Name("backup.chunks"),
          Vector.empty,
          Vector(Plan.Key("histmersion.http.stream-chunk-bytes"))
        )(building =>
          val value = building.config.resolved.getValue("histmersion.http.stream-chunk-bytes")
          (for
            files <- ConfigReader[Files.Count].from(value)
            response <- ConfigReader[Response.ChunkSize].from(value)
          yield Chunks(files, response)).left.map(_ => malformed)
        )(using Hot.Release.nothing, outbound)
        .map(hot => Live.of(graph, hot))
    yield Settings(settings, chunk)

  def live(configured: Settings, database: DatabaseSettings, search: Option[String], clock: Clock): BackupWiring^ =
    val settings = configured.backups
    val chunk = configured.chunks
    val roots = Root.searchPath(search)
    val archives: Backup.Archives = LiveArchives(
      settings,
      database,
      roots,
      new Live[Files.Count]:
        def current: Files.Count = chunk.current.files
      ,
      BackupsConfig.output,
      BackupsConfig.grace,
      Contributions.registered.contributions.flatMap(_.backup.rowsLeftOut),
      clock
    )
    val permit = Permit()
    val service: BackupService = BackupService(archives, permit)
    val jobs: BackupJobs = BackupJobs(service, clock)
    BackupWiring(
      service,
      jobs,
      settings,
      new Live[Response.ChunkSize]:
        def current: Response.ChunkSize = chunk.current.response
      ,
      new Live[Files.Count]:
        def current: Files.Count = chunk.current.files
      ,
      permit,
      new MergeApply.Backups:
        def create(creator: Creator)(using granted: Granted.SettingsWrite): Either[Problems, Backup.File] =
          val _ = (creator, granted)
          archives.create(Backup.Time.now(clock), Backup.Keep.every).map(_.file)
    )

  private def malformed: Problems = NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.backups")))

  final case class Settings(backups: Live[Backup.Settings], chunks: Live[Chunks])
  final case class Chunks(files: Files.Count, response: Response.ChunkSize)
