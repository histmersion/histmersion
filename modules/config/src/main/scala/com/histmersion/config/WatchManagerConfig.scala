package com.histmersion
package config

import hearth.kindlings.sconfigderivation.ConfigReader
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{movesTo, FeaturePlace}

@movesTo(FeaturePlace.LibraryWorkflows)
final case class WatchManagerConfig(
    maxRuns: WatchManagerConfig.MaxRuns,
    cron: WatchManagerConfig.Cron,
    autoIngestPerDay: WatchManagerConfig.AutoIngestPerDay,
    drainPerTick: WatchManagerConfig.DrainPerTick = WatchManagerConfig.DrainPerTick(3)
) derives ConfigReader

object WatchManagerConfig:
  type MaxRuns = MaxRuns.T
  object MaxRuns extends Newtype[Int, Pure]
  type Cron = Cron.T
  object Cron extends Newtype[String, Pure]
  type AutoIngestPerDay = AutoIngestPerDay.T
  object AutoIngestPerDay extends Newtype[Int, Pure]
  type DrainPerTick = DrainPerTick.T
  object DrainPerTick extends Newtype[Int, Pure]
