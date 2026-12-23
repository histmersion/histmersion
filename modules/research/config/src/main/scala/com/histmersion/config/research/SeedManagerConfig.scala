package com.histmersion
package config.research

import domain.automation.autopilot.AutopilotPolicy
import domain.automation.managers.Manager
import domain.research.workflows.SeedManagerKind
import kernel.boundary.config.NewtypeConfig.given

import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader}
import org.ekrich.config.Config

final case class SeedManagerConfig(maxRuns: Manager.Config.Count) derives ConfigReader

object SeedManagerConfig:
  final case class Plans(minSources: Manager.Config.Count, maxArticles: Manager.Config.Count) derives ConfigReader

  final case class Depths(maxGoalDepth: SeedManagerKind.Depth) derives ConfigReader

  final case class Unfinished(maxUnfinishedGoals: AutopilotPolicy.Count) derives ConfigReader

  def read(root: Config): Either[ConfigDecodingError, SeedManagerKind.Settings] =
    for
      manager <- ConfigReader[SeedManagerConfig].from(root.getValue("histmersion.agents.managers.seed"))
      plans <- ConfigReader[Plans].from(root.getValue("histmersion.agents.seed"))
      depths <- ConfigReader[Depths].from(root.getValue("histmersion.agents.approvals.auto"))
      unfinished <- ConfigReader[Unfinished].from(root.getValue("histmersion.agents.autopilot"))
    yield SeedManagerKind.Settings(
      maxRuns = manager.maxRuns,
      minSources = plans.minSources,
      maxArticles = plans.maxArticles,
      maxGoalDepth = depths.maxGoalDepth,
      maxUnfinishedGoals = unfinished.maxUnfinishedGoals
    )
