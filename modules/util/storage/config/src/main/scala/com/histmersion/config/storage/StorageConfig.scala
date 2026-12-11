package com.histmersion
package config.storage

import kernel.boundary.config.NewtypeConfig.given
import util.storage.inspection.Measurement

import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader}
import org.ekrich.config.Config

final case class StorageConfig(maxEntries: Measurement.Entries, maxMillis: Measurement.Millis) derives ConfigReader:
  def limits: Measurement.Limits = Measurement.Limits(maxEntries, maxMillis)

object StorageConfig:
  final case class Block(storage: StorageConfig) derives ConfigReader
  final case class Root(histmersion: Block) derives ConfigReader

  def settings(root: Config): Either[ConfigDecodingError, StorageConfig] =
    ConfigReader[Root].from(root.root).map(_.histmersion.storage)
