package com.histmersion
package config.automation

import domain.automation.autopilot.{AutopilotPolicy, AutopilotUpkeep}
import domain.automation.managers.Cron
import kernel.boundary.config.NewtypeConfig.given

import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader}
import org.ekrich.config.Config

final case class AutopilotConfig(backupHours: AutopilotPolicy.Hours, lintHours: AutopilotPolicy.Hours)
    derives ConfigReader

object AutopilotConfig:
  final case class Settings(backupHours: AutopilotPolicy.Hours, lintHours: AutopilotPolicy.Hours) derives CanEqual

  final case class Agents(autopilot: AutopilotConfig) derives ConfigReader
  final case class Root(histmersion: RootAgents) derives ConfigReader
  final case class RootAgents(agents: Agents) derives ConfigReader

  final case class Upkeep(
      ensureMinutes: AutopilotPolicy.Minutes,
      watchCron: Cron.Text,
      seedCron: Cron.Text,
      finishedWatchCron: Cron.Text,
      watchIngestPerDay: AutopilotPolicy.Count,
      extendMinNew: AutopilotPolicy.Count,
      nextArticleHours: AutopilotPolicy.Hours
  ) derives ConfigReader

  def upkeep(root: Config): Either[ConfigDecodingError, AutopilotUpkeep.Settings] =
    ConfigReader[Upkeep]
      .from(root.getValue("histmersion.agents.autopilot"))
      .map(read =>
        AutopilotUpkeep.Settings(
          ensureMinutes = read.ensureMinutes,
          policy = AutopilotPolicy.Settings(
            watchCron = read.watchCron,
            seedCron = read.seedCron,
            finishedWatchCron = read.finishedWatchCron,
            watchIngestPerDay = read.watchIngestPerDay,
            extendMinNew = read.extendMinNew
          ),
          nextArticleHours = read.nextArticleHours
        )
      )

  def settings(root: Config): Either[ConfigDecodingError, Settings] =
    ConfigReader[Root].from(root.root).map { found =>
      val autopilot = found.histmersion.agents.autopilot
      Settings(backupHours = autopilot.backupHours, lintHours = autopilot.lintHours)
    }
