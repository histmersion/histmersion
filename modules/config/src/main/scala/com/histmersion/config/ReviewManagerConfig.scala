package com.histmersion
package config

import hearth.kindlings.sconfigderivation.ConfigReader
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{movesTo, FeaturePlace}
import com.histmersion.lint.{tolerated, LintRule}

@movesTo(FeaturePlace.ResearchWorkflows)
final case class ReviewManagerConfig(
    maxRuns: ReviewManagerConfig.MaxRuns,
    rounds: ReviewManagerConfig.Rounds,
    maxRunsPerArticle: ReviewManagerConfig.MaxRunsPerArticle,
    noProgressRuns: ReviewManagerConfig.NoProgressRuns,
    reopenLimit: ReviewManagerConfig.ReopenLimit,
    cooldownMinutes: ReviewManagerConfig.CooldownMinutes,
    lowWater: ReviewManagerConfig.LowWater,
    refillBatch: ReviewManagerConfig.RefillBatch,
    staleAfterDays: ReviewManagerConfig.StaleAfterDays,
    inferFilter: ReviewManagerConfig.InferFilter = ReviewManagerConfig.InferFilter(true),
    staleScanMinutes: ReviewManagerConfig.StaleScanMinutes = ReviewManagerConfig.StaleScanMinutes(60),
    extendMinNew: ReviewManagerConfig.ExtendMinNew = ReviewManagerConfig.ExtendMinNew(0),
    extendCooldownDays: ReviewManagerConfig.ExtendCooldownDays = ReviewManagerConfig.ExtendCooldownDays(14)
) derives ConfigReader

object ReviewManagerConfig:
  type MaxRuns = MaxRuns.T
  object MaxRuns extends Newtype[Int, Pure]
  type Rounds = Rounds.T
  object Rounds extends Newtype[Int, Pure]
  type MaxRunsPerArticle = MaxRunsPerArticle.T
  @tolerated(LintRule.G9Prefix, "pending G9 (namespaces, not prefixes)")
  object MaxRunsPerArticle extends Newtype[Int, Pure]
  type NoProgressRuns = NoProgressRuns.T
  object NoProgressRuns extends Newtype[Int, Pure]
  type ReopenLimit = ReopenLimit.T
  object ReopenLimit extends Newtype[Int, Pure]
  type CooldownMinutes = CooldownMinutes.T
  object CooldownMinutes extends Newtype[Int, Pure]
  type LowWater = LowWater.T
  object LowWater extends Newtype[Int, Pure]
  type RefillBatch = RefillBatch.T
  object RefillBatch extends Newtype[Int, Pure]
  type StaleAfterDays = StaleAfterDays.T
  object StaleAfterDays extends Newtype[Int, Pure]
  type InferFilter = InferFilter.T
  object InferFilter extends Newtype[Boolean, Pure]
  type StaleScanMinutes = StaleScanMinutes.T
  object StaleScanMinutes extends Newtype[Int, Pure]
  type ExtendMinNew = ExtendMinNew.T
  object ExtendMinNew extends Newtype[Int, Pure]
  type ExtendCooldownDays = ExtendCooldownDays.T
  object ExtendCooldownDays extends Newtype[Int, Pure]
