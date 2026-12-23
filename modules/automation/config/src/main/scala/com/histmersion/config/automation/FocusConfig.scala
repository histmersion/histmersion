package com.histmersion
package config.automation

import domain.automation.focus.GoalFocus
import domain.automation.scheduler.Stalls
import kernel.boundary.config.NewtypeConfig.given

import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader}
import org.ekrich.config.Config

final case class FocusConfig(
    maxActiveGoals: GoalFocus.Count,
    focusRatio: GoalFocus.Count,
    focusQueueShown: GoalFocus.Count,
    stallDays: Stalls.Days,
    maxUnfinishedGoals: GoalFocus.Count
) derives ConfigReader

object FocusConfig:
  final case class Settings(
      max: GoalFocus.Count,
      queueShown: GoalFocus.Count,
      stallDays: Stalls.Days,
      maxUnfinished: GoalFocus.Count,
      minSources: GoalFocus.Count
  ) derives CanEqual

  final case class Seed(minSources: GoalFocus.Count) derives ConfigReader
  final case class Agents(autopilot: FocusConfig, seed: Seed) derives ConfigReader
  final case class Root(histmersion: RootAgents) derives ConfigReader
  final case class RootAgents(agents: Agents) derives ConfigReader

  def settings(root: Config): Either[ConfigDecodingError, Settings] =
    ConfigReader[Root].from(root.root).map { found =>
      val autopilot = found.histmersion.agents.autopilot
      Settings(
        max = autopilot.maxActiveGoals,
        queueShown = autopilot.focusQueueShown,
        stallDays = autopilot.stallDays,
        maxUnfinished = autopilot.maxUnfinishedGoals,
        minSources = found.histmersion.agents.seed.minSources
      )
    }
