package com.histmersion
package config

import hearth.kindlings.sconfigderivation.ConfigReader
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{movesTo, FeaturePlace}

@movesTo(FeaturePlace.AutomationAutopilot)
final case class AgentAutopilotConfig(
    ensureMinutes: AgentAutopilotConfig.EnsureMinutes = AgentAutopilotConfig.EnsureMinutes(5),
    ingestPerDay: AgentAutopilotConfig.IngestPerDay = AgentAutopilotConfig.IngestPerDay(20),
    watchIngestPerDay: AgentAutopilotConfig.WatchIngestPerDay = AgentAutopilotConfig.WatchIngestPerDay(5),
    watchCron: AgentAutopilotConfig.WatchCron = AgentAutopilotConfig.WatchCron("@weekly"),
    seedCron: AgentAutopilotConfig.SeedCron = AgentAutopilotConfig.SeedCron("@weekly"),
    finishedWatchCron: AgentAutopilotConfig.FinishedWatchCron = AgentAutopilotConfig.FinishedWatchCron("@monthly"),
    extendMinNew: AgentAutopilotConfig.ExtendMinNew = AgentAutopilotConfig.ExtendMinNew(3),
    backupHours: AgentAutopilotConfig.BackupHours = AgentAutopilotConfig.BackupHours(24),
    lintHours: AgentAutopilotConfig.LintHours = AgentAutopilotConfig.LintHours(24),
    maxActiveGoals: AgentAutopilotConfig.MaxActiveGoals = AgentAutopilotConfig.MaxActiveGoals(8),
    focusRatio: AgentAutopilotConfig.FocusRatio = AgentAutopilotConfig.FocusRatio(3),
    maxOpenSubGoals: AgentAutopilotConfig.MaxOpenSubGoals = AgentAutopilotConfig.MaxOpenSubGoals(5),
    focusQueueShown: AgentAutopilotConfig.FocusQueueShown = AgentAutopilotConfig.FocusQueueShown(10),
    ingestBacklogShare: AgentAutopilotConfig.IngestBacklogShare = AgentAutopilotConfig.IngestBacklogShare(0.0),
    ingestCeiling: AgentAutopilotConfig.IngestCeiling = AgentAutopilotConfig.IngestCeiling(100),
    digestHour: AgentAutopilotConfig.DigestHour = AgentAutopilotConfig.DigestHour(7),
    stallDays: AgentAutopilotConfig.StallDays = AgentAutopilotConfig.StallDays(3),
    nextArticleHours: AgentAutopilotConfig.NextArticleHours = AgentAutopilotConfig.NextArticleHours(24),
    maxUnfinishedGoals: AgentAutopilotConfig.MaxUnfinishedGoals = AgentAutopilotConfig.MaxUnfinishedGoals(10)
) derives ConfigReader

object AgentAutopilotConfig:
  type EnsureMinutes = EnsureMinutes.T
  object EnsureMinutes extends Newtype[Int, Pure]
  type IngestPerDay = IngestPerDay.T
  object IngestPerDay extends Newtype[Int, Pure]
  type WatchIngestPerDay = WatchIngestPerDay.T
  object WatchIngestPerDay extends Newtype[Int, Pure]
  type WatchCron = WatchCron.T
  object WatchCron extends Newtype[String, Pure]
  type SeedCron = SeedCron.T
  object SeedCron extends Newtype[String, Pure]
  type FinishedWatchCron = FinishedWatchCron.T
  object FinishedWatchCron extends Newtype[String, Pure]
  type ExtendMinNew = ExtendMinNew.T
  object ExtendMinNew extends Newtype[Int, Pure]
  type BackupHours = BackupHours.T
  object BackupHours extends Newtype[Int, Pure]
  type LintHours = LintHours.T
  object LintHours extends Newtype[Int, Pure]
  type MaxActiveGoals = MaxActiveGoals.T
  object MaxActiveGoals extends Newtype[Int, Pure]
  type FocusRatio = FocusRatio.T
  object FocusRatio extends Newtype[Int, Pure]
  type MaxOpenSubGoals = MaxOpenSubGoals.T
  object MaxOpenSubGoals extends Newtype[Int, Pure]
  type FocusQueueShown = FocusQueueShown.T
  object FocusQueueShown extends Newtype[Int, Pure]
  type IngestBacklogShare = IngestBacklogShare.T
  object IngestBacklogShare extends Newtype[Double, Pure]
  type IngestCeiling = IngestCeiling.T
  object IngestCeiling extends Newtype[Int, Pure]
  type DigestHour = DigestHour.T
  object DigestHour extends Newtype[Int, Pure]
  type StallDays = StallDays.T
  object StallDays extends Newtype[Int, Pure]
  type NextArticleHours = NextArticleHours.T
  object NextArticleHours extends Newtype[Int, Pure]
  type MaxUnfinishedGoals = MaxUnfinishedGoals.T
  object MaxUnfinishedGoals extends Newtype[Int, Pure]
