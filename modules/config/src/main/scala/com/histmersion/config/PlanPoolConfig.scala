package com.histmersion
package config

import hearth.kindlings.sconfigderivation.ConfigReader
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{movesTo, FeaturePlace}

@movesTo(FeaturePlace.AutomationAgents)
final case class PlanPoolConfig(
    floors: PlanPoolConfig.Floors,
    maxCallsInFlight: PlanPoolConfig.MaxCallsInFlight,
    refreshEveryMinutes: ScheduledRefresh = ScheduledRefresh.Off
) derives ConfigReader

object PlanPoolConfig:
  type Floors = Floors.T
  object Floors extends Newtype[String, Pure]
  type MaxCallsInFlight = MaxCallsInFlight.T
  object MaxCallsInFlight extends Newtype[Int, Pure]
