package com.histmersion
package config.library

import domain.library.acquisition.Scholarly
import domain.library.workflows.CurrencyCheck
import kernel.boundary.config.NewtypeConfig.given

import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader}
import org.ekrich.config.Config

final case class CurrencyConfig(currencySources: CurrencyCheck.Limit, followupsPerSource: DiscoveryConfig.Count)
    derives ConfigReader:
  def settings: CurrencyCheck.Settings = CurrencyCheck.Settings(
    currencySources,
    Scholarly.Limit.lift.carried(followupsPerSource)
  )

object CurrencyConfig:
  def settings(root: Config): Either[ConfigDecodingError, CurrencyCheck.Settings] =
    ConfigReader[CurrencyConfig].from(root.getValue("histmersion.agents.scheduler")).map(_.settings)
