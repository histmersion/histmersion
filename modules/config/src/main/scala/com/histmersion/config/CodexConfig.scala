package com.histmersion
package config

import hearth.kindlings.sconfigderivation.ConfigReader
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{movesTo, FeaturePlace}
import com.histmersion.lint.{tolerated, LintRule}

@movesTo(FeaturePlace.AutomationAgents)
final case class CodexConfig(
    command: CodexConfig.Command,
    home: CodexConfig.Home,
    useApiKey: CodexConfig.UseApiKey,
    timeoutSeconds: CodexConfig.TimeoutSeconds,
    appServer: CodexConfig.AppServer,
    toolOutputTokens: CodexConfig.ToolOutputTokens = CodexConfig.ToolOutputTokens(0),
    baseInstructions: CodexConfig.BaseInstructions = CodexConfig.BaseInstructions("lean"),
    keepSessionsDays: CodexConfig.KeepSessionsDays = CodexConfig.KeepSessionsDays(14),
    vacuum: CodexConfig.Vacuum = CodexConfig.Vacuum(true),
    retentionEveryHours: CodexConfig.RetentionEveryHours = CodexConfig.RetentionEveryHours(24),
    sqlite: CodexConfig.Sqlite = CodexConfig.Sqlite("sqlite3")
) derives ConfigReader:
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def leanBase: Boolean = !baseInstructions.value.trim.equalsIgnoreCase("builtin")

object CodexConfig:

  type Command = Command.T
  object Command extends Newtype[String, Pure]
  type Home = Home.T
  object Home extends Newtype[String, Pure]
  type UseApiKey = UseApiKey.T
  object UseApiKey extends Newtype[Boolean, Pure]
  type TimeoutSeconds = TimeoutSeconds.T
  object TimeoutSeconds extends Newtype[Int, Pure]
  type AppServer = AppServer.T
  object AppServer extends Newtype[Boolean, Pure]
  type ToolOutputTokens = ToolOutputTokens.T
  object ToolOutputTokens extends Newtype[Int, Pure]
  type BaseInstructions = BaseInstructions.T
  object BaseInstructions extends Newtype[String, Pure]
  type KeepSessionsDays = KeepSessionsDays.T
  object KeepSessionsDays extends Newtype[Int, Pure]
  type Vacuum = Vacuum.T
  object Vacuum extends Newtype[Boolean, Pure]
  type RetentionEveryHours = RetentionEveryHours.T
  object RetentionEveryHours extends Newtype[Int, Pure]
  type Sqlite = Sqlite.T
  object Sqlite extends Newtype[String, Pure]
