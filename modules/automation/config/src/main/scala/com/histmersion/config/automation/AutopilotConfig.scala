package com.histmersion
package config.automation

import domain.automation.autopilot.AutopilotPolicy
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

  def settings(root: Config): Either[ConfigDecodingError, Settings] =
    ConfigReader[Root].from(root.root).map { found =>
      val autopilot = found.histmersion.agents.autopilot
      Settings(backupHours = autopilot.backupHours, lintHours = autopilot.lintHours)
    }
