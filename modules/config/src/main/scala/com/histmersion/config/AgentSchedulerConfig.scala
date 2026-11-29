package com.histmersion
package config

import hearth.kindlings.sconfigderivation.ConfigReader
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{movesTo, FeaturePlace}

@movesTo(FeaturePlace.AutomationScheduler)
final case class AgentSchedulerConfig(
    enabled: AgentSchedulerConfig.Enabled,
    minIntervalMinutes: AgentSchedulerConfig.MinIntervalMinutes,
    currencySources: AgentSchedulerConfig.CurrencySources,
    followupsPerSource: AgentSchedulerConfig.FollowupsPerSource,
    discoverPerQuery: AgentSchedulerConfig.DiscoverPerQuery,
    sweepCandidates: AgentSchedulerConfig.SweepCandidates,
    strategy: AgentSchedulerConfig.Strategy = AgentSchedulerConfig.Strategy("type-balanced"),
    agingHours: AgentSchedulerConfig.AgingHours = AgentSchedulerConfig.AgingHours(24),
    maxWaitHours: AgentSchedulerConfig.MaxWaitHours = AgentSchedulerConfig.MaxWaitHours(72),
    minShare: AgentSchedulerConfig.MinShare = AgentSchedulerConfig.MinShare(0.05),
    typeWeights: AgentSchedulerConfig.TypeWeights = AgentSchedulerConfig.DefaultWeights,
    typePriorities: AgentSchedulerConfig.TypePriorities = AgentSchedulerConfig.DefaultPriorities,
    poolOvercommit: AgentSchedulerConfig.PoolOvercommit = AgentSchedulerConfig.PoolOvercommit(2),
    gatheringSlots: AgentSchedulerConfig.GatheringSlots = AgentSchedulerConfig.GatheringSlots(1),
    shareWindow: AgentSchedulerConfig.ShareWindow = AgentSchedulerConfig.ShareWindow(100),
    seedGoalsPerTick: AgentSchedulerConfig.SeedGoalsPerTick = AgentSchedulerConfig.SeedGoalsPerTick(2),
    seedEveryHours: AgentSchedulerConfig.SeedEveryHours = AgentSchedulerConfig.SeedEveryHours(24),
    seedIngestPerGoal: AgentSchedulerConfig.SeedIngestPerGoal = AgentSchedulerConfig.SeedIngestPerGoal(5)
) derives ConfigReader

object AgentSchedulerConfig:
  type Enabled = Enabled.T
  object Enabled extends Newtype[Boolean, Pure]
  type MinIntervalMinutes = MinIntervalMinutes.T
  object MinIntervalMinutes extends Newtype[Int, Pure]
  type CurrencySources = CurrencySources.T
  object CurrencySources extends Newtype[Int, Pure]
  type FollowupsPerSource = FollowupsPerSource.T
  object FollowupsPerSource extends Newtype[Int, Pure]
  type DiscoverPerQuery = DiscoverPerQuery.T
  object DiscoverPerQuery extends Newtype[Int, Pure]
  type SweepCandidates = SweepCandidates.T
  object SweepCandidates extends Newtype[Int, Pure]
  type Strategy = Strategy.T
  object Strategy extends Newtype[String, Pure]
  type AgingHours = AgingHours.T
  object AgingHours extends Newtype[Int, Pure]
  type MaxWaitHours = MaxWaitHours.T
  object MaxWaitHours extends Newtype[Int, Pure]
  type MinShare = MinShare.T
  object MinShare extends Newtype[Double, Pure]
  type TypeWeights = TypeWeights.T
  object TypeWeights extends Newtype[String, Pure]
  type TypePriorities = TypePriorities.T
  object TypePriorities extends Newtype[String, Pure]
  type PoolOvercommit = PoolOvercommit.T
  object PoolOvercommit extends Newtype[Int, Pure]
  type GatheringSlots = GatheringSlots.T
  object GatheringSlots extends Newtype[Int, Pure]
  type ShareWindow = ShareWindow.T
  object ShareWindow extends Newtype[Int, Pure]
  type SeedGoalsPerTick = SeedGoalsPerTick.T
  object SeedGoalsPerTick extends Newtype[Int, Pure]
  type SeedEveryHours = SeedEveryHours.T
  object SeedEveryHours extends Newtype[Int, Pure]
  type SeedIngestPerGoal = SeedIngestPerGoal.T
  object SeedIngestPerGoal extends Newtype[Int, Pure]

  val DefaultWeights: TypeWeights = TypeWeights(
    "review=3, compile=3, enrich=3, propose=2, goal-plan=2, sweep=2, extend=1, filter=1, currency=1"
  )

  val DefaultPriorities: TypePriorities =
    TypePriorities("review=9, compile=8, extend=7, filter=6, propose=5, goal-plan=4, enrich=3, sweep=2, currency=1")
