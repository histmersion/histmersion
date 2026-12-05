package com.histmersion.config.catalogue

import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader}
import org.ekrich.config.Config

final case class PeriodsConfig(periodoUrl: String, periodoCollections: String, seedFile: String) derives ConfigReader

object PeriodsConfig:
  final case class Block(periods: PeriodsConfig) derives ConfigReader

  final case class Root(histmersion: Block) derives ConfigReader

  def settings(root: Config): Either[ConfigDecodingError, PeriodsConfig] =
    ConfigReader[Root].from(root.root).map(_.histmersion.periods)

  def collections(config: PeriodsConfig): Vector[String] =
    config.periodoCollections.split(',').toVector.map(_.trim).filter(_.nonEmpty)
