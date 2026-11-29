package com.histmersion
package config

import hearth.kindlings.sconfigderivation.ConfigReader
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{movesTo, FeaturePlace}
import com.histmersion.lint.{tolerated, LintRule}

@movesTo(FeaturePlace.AutomationAgents)
final case class ClaudeCodeConfig(
    command: ClaudeCodeConfig.Command,
    configDir: ClaudeCodeConfig.ConfigDir,
    extraArgs: ClaudeCodeConfig.ExtraArgs,
    useApiKey: ClaudeCodeConfig.UseApiKey,
    allowNonLoopback: ClaudeCodeConfig.AllowNonLoopback,
    mcpUrl: ClaudeCodeConfig.McpUrl,
    timeoutSeconds: ClaudeCodeConfig.TimeoutSeconds,
    limitCooldownMinutes: ClaudeCodeConfig.LimitCooldownMinutes,
    disableSlashCommands: ClaudeCodeConfig.DisableSlashCommands,
    env: Map[ClaudeCodeConfig.EnvKey, Option[ClaudeCodeConfig.EnvValue]]
) derives ConfigReader:
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def envChanges: List[(ClaudeCodeConfig.EnvKey, Option[ClaudeCodeConfig.EnvValue])] =
    env.toList
      .map((k, v) => ClaudeCodeConfig.EnvKey(k.value.trim) -> v.filter(_.value.trim.nonEmpty))
      .filter(_._1.value.nonEmpty)
      .sortBy(_._1.value)

object ClaudeCodeConfig:
  type Command = Command.T
  object Command extends Newtype[String, Pure]
  type ConfigDir = ConfigDir.T
  object ConfigDir extends Newtype[String, Pure]
  type ExtraArgs = ExtraArgs.T
  object ExtraArgs extends Newtype[String, Pure]
  type UseApiKey = UseApiKey.T
  object UseApiKey extends Newtype[Boolean, Pure]
  type AllowNonLoopback = AllowNonLoopback.T
  object AllowNonLoopback extends Newtype[Boolean, Pure]
  type McpUrl = McpUrl.T
  object McpUrl extends Newtype[String, Pure]
  type TimeoutSeconds = TimeoutSeconds.T
  object TimeoutSeconds extends Newtype[Int, Pure]
  type LimitCooldownMinutes = LimitCooldownMinutes.T
  object LimitCooldownMinutes extends Newtype[Int, Pure]
  type DisableSlashCommands = DisableSlashCommands.T
  object DisableSlashCommands extends Newtype[Boolean, Pure]
  type EnvKey = EnvKey.T
  object EnvKey extends Newtype[String, Pure]:
    @tolerated(LintRule.Derives, "pending G18 (derives instead of hand-written givens)")
    @tolerated(LintRule.SilentPure, "pending G44 (a Pure newtype's option/either never fails)")
    given ConfigReader[Map[EnvKey, Option[EnvValue]]] =
      ConfigReader.derived[Map[String, Option[EnvValue]]].emap { byName =>
        byName.foldLeft[Either[String, Map[EnvKey, Option[EnvValue]]]](Right(Map.empty)) { case (acc, (name, v)) =>
          for
            done <- acc
            k <- EnvKey.either(name)
          yield done.updated(k, v)
        }
      }
  type EnvValue = EnvValue.T
  object EnvValue extends Newtype[String, Pure]
