package com.histmersion
package config.library

import domain.library.workflows.AutoEnrich

import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader}
import org.ekrich.config.Config

final case class AutoEnrichConfig(enabled: Boolean, autoEnrich: Boolean) derives ConfigReader:
  def settings: AutoEnrich.Settings = AutoEnrich.Settings(
    agents = if enabled then AutoEnrich.Switch.On else AutoEnrich.Switch.Off,
    autoEnrich = if autoEnrich then AutoEnrich.Switch.On else AutoEnrich.Switch.Off
  )

object AutoEnrichConfig:
  def settings(root: Config): Either[ConfigDecodingError, AutoEnrich.Settings] =
    ConfigReader[AutoEnrichConfig].from(root.getValue("histmersion.agents")).map(_.settings)
