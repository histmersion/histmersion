package com.histmersion
package config

import hearth.kindlings.sconfigderivation.ConfigReader
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{movesTo, FeaturePlace}

@movesTo(FeaturePlace.AutomationAgents)
final case class ClaudePlanConfig(
    floors: ClaudePlanConfig.Floors,
    maxCallsInFlight: ClaudePlanConfig.MaxCallsInFlight,
    refresh: ClaudePlanConfig.Refresh,
    probeModel: ClaudePlanConfig.ProbeModel,
    probeMaxTokens: ClaudePlanConfig.ProbeMaxTokens,
    probeTimeoutSeconds: ClaudePlanConfig.ProbeTimeoutSeconds,
    refreshEveryMinutes: ScheduledRefresh = ScheduledRefresh.Off
) derives ConfigReader

object ClaudePlanConfig:
  type Floors = Floors.T
  object Floors extends Newtype[String, Pure]
  type MaxCallsInFlight = MaxCallsInFlight.T
  object MaxCallsInFlight extends Newtype[Int, Pure]
  type Refresh = Refresh.T
  object Refresh extends Newtype[String, Pure]
  type ProbeModel = ProbeModel.T
  object ProbeModel extends Newtype[String, Pure]
  type ProbeMaxTokens = ProbeMaxTokens.T
  object ProbeMaxTokens extends Newtype[Int, Pure]
  type ProbeTimeoutSeconds = ProbeTimeoutSeconds.T
  object ProbeTimeoutSeconds extends Newtype[Int, Pure]
