package com.histmersion
package config.library

import domain.automation.managers.{Cron, Manager}
import domain.library.managers.{IngestBacklog, WatchKind}
import kernel.boundary.config.NewtypeConfig.given

import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader}
import org.ekrich.config.Config

final case class WatchManagerConfig(
    maxRuns: Manager.Config.Count,
    cron: Cron.Text,
    autoIngestPerDay: Manager.Config.Count,
    drainPerTick: IngestBacklog.Count
) derives ConfigReader:
  def settings: WatchKind.Settings =
    WatchKind.Settings(cron = cron, maxRuns = maxRuns, autoIngestPerDay = autoIngestPerDay)

object WatchManagerConfig:
  def settings(root: Config): Either[ConfigDecodingError, WatchKind.Settings] =
    read(root).map(_.settings)

  def backlog(root: Config, retries: Manager.Retries): Either[ConfigDecodingError, IngestBacklog.Settings] =
    read(root).map(found => IngestBacklog.Settings(found.drainPerTick, found.autoIngestPerDay, retries))

  private def read(root: Config): Either[ConfigDecodingError, WatchManagerConfig] =
    ConfigReader[WatchManagerConfig].from(root.getValue("histmersion.agents.managers.watch"))
