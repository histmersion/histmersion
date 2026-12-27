package com.histmersion
package config.library

import domain.library.managers.Seeding
import kernel.boundary.config.NewtypeConfig.given

import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader}
import io.scalaland.chimney.dsl.*
import org.ekrich.config.Config

final case class SeedingConfig(
    seedGoalsPerTick: Seeding.Count,
    seedEveryHours: Seeding.Hours,
    seedIngestPerGoal: Seeding.Count
) derives ConfigReader:
  def settings: Seeding.Settings =
    this
      .into[Seeding.Settings]
      .withFieldRenamed(_.seedGoalsPerTick, _.goalsPerTick)
      .withFieldRenamed(_.seedEveryHours, _.everyHours)
      .withFieldRenamed(_.seedIngestPerGoal, _.ingestPerGoal)
      .transform

object SeedingConfig:
  def settings(root: Config): Either[ConfigDecodingError, Seeding.Settings] =
    ConfigReader[SeedingConfig].from(root.getValue("histmersion.agents.scheduler")).map(_.settings)
