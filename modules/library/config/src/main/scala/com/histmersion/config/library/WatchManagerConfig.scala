package com.histmersion
package config.library

import domain.automation.managers.{Cron, Manager}
import domain.library.managers.WatchKind
import kernel.boundary.config.NewtypeConfig.given

import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader}
import org.ekrich.config.Config

final case class WatchManagerConfig(
    maxRuns: Manager.Config.Count,
    cron: Cron.Text,
    autoIngestPerDay: Manager.Config.Count
) derives ConfigReader:
  def settings: WatchKind.Settings =
    WatchKind.Settings(cron = cron, maxRuns = maxRuns, autoIngestPerDay = autoIngestPerDay)

object WatchManagerConfig:
  def settings(root: Config): Either[ConfigDecodingError, WatchKind.Settings] =
    ConfigReader[WatchManagerConfig].from(root.getValue("histmersion.agents.managers.watch")).map(_.settings)
