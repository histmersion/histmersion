package com.histmersion
package config.research

import domain.research.workflows.ReviewManagerPolicy
import kernel.boundary.config.NewtypeConfig.given

import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader}
import org.ekrich.config.Config

final case class ReviewManagerConfig(
    maxRuns: ReviewManagerPolicy.Count,
    rounds: ReviewManagerPolicy.Count,
    maxRunsPerArticle: ReviewManagerPolicy.Count,
    noProgressRuns: ReviewManagerPolicy.Count,
    reopenLimit: ReviewManagerPolicy.Count,
    cooldownMinutes: ReviewManagerPolicy.Count,
    lowWater: ReviewManagerPolicy.Count,
    refillBatch: ReviewManagerPolicy.Count,
    staleAfterDays: ReviewManagerPolicy.Count,
    staleScanMinutes: ReviewManagerPolicy.Count,
    inferFilter: ReviewManagerPolicy.Switch,
    extendMinNew: ReviewManagerPolicy.Count,
    extendCooldownDays: ReviewManagerPolicy.Count
) derives ConfigReader:
  def settings(roundsCap: ReviewManagerPolicy.Count): ReviewManagerPolicy.Settings = ReviewManagerPolicy.Settings(
    maxRuns = maxRuns,
    rounds = rounds,
    maxRunsPerArticle = maxRunsPerArticle,
    noProgressRuns = noProgressRuns,
    reopenLimit = reopenLimit,
    cooldownMinutes = cooldownMinutes,
    lowWater = lowWater,
    refillBatch = refillBatch,
    staleAfterDays = staleAfterDays,
    staleScanMinutes = staleScanMinutes,
    inferFilter = inferFilter,
    extendMinNew = extendMinNew,
    extendCooldownDays = extendCooldownDays,
    roundsCap = roundsCap
  )

object ReviewManagerConfig:
  final case class Rounds(roundsCap: ReviewManagerPolicy.Count) derives ConfigReader

  def read(root: Config): Either[ConfigDecodingError, ReviewManagerPolicy.Settings] =
    for
      manager <- ConfigReader[ReviewManagerConfig].from(root.getValue("histmersion.agents.managers.review"))
      rounds <- ConfigReader[Rounds].from(root.getValue("histmersion.agents.review"))
    yield manager.settings(rounds.roundsCap)
