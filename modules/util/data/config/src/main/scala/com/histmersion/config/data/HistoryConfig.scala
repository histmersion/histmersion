package com.histmersion
package config.data

import kernel.boundary.config.NewtypeConfig.given
import util.data.exchange.{Bundle, History}

import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader}
import io.scalaland.chimney.dsl.*
import org.ekrich.config.Config

final case class HistoryConfig(
    listLimit: Bundle.PageSize,
    ledgerLimit: Bundle.PageSize,
    queueLabelChars: History.Characters
) derives ConfigReader:
  def settings: History.Settings = this.transformInto[History.Settings]

object HistoryConfig:
  final case class Block(mergeHistory: HistoryConfig) derives ConfigReader
  final case class RootConfig(histmersion: Block) derives ConfigReader
  def read(config: Config): Either[ConfigDecodingError, History.Settings] =
    ConfigReader[RootConfig].from(config.root).map(_.histmersion.mergeHistory.settings)
