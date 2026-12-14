package com.histmersion
package config.data

import kernel.boundary.config.NewtypeConfig.given
import util.data.maintenance.Maintenance

import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader}
import org.ekrich.config.Config

final case class MaintenanceConfig(vacuumTables: Maintenance.Selection) derives ConfigReader:
  def settings: Maintenance.Settings =
    Maintenance.Settings(Maintenance.Selection.tables(Vector(vacuumTables), Vector.empty))

object MaintenanceConfig:
  final case class Block(maintenance: MaintenanceConfig) derives ConfigReader
  final case class Root(histmersion: Block) derives ConfigReader
  def settings(config: Config): Either[ConfigDecodingError, Maintenance.Settings] =
    ConfigReader[Root].from(config.root).map(_.histmersion.maintenance.settings)
