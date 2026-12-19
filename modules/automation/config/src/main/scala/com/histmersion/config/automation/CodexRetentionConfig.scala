package com.histmersion
package config.automation

import domain.automation.models.CodexRetention
import kernel.Newtype
import kernel.boundary.config.NewtypeConfig.given
import util.process.{Run, Tool}

import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader}
import hearth.kindlings.sconfigderivation.annotations.configKey
import io.github.iltotore.iron.constraint.numeric.Positive
import org.ekrich.config.Config

import java.time.Duration

final case class CodexRetentionConfig(
    keepSessionsDays: CodexRetention.Days,
    vacuum: Boolean,
    retentionEveryHours: CodexRetention.Hours,
    sqlite: Tool,
    vacuumSeconds: CodexRetentionConfig.Seconds
) derives ConfigReader

object CodexRetentionConfig:
  type Seconds = Seconds.T
  object Seconds extends Newtype[Long, Positive]:
    private[CodexRetentionConfig] def time(seconds: Seconds): Either[ConfigDecodingError, Run.Time] =
      Run.Time
        .from(Duration.ofSeconds(unwrap(seconds)))
        .left
        .map(_ => ConfigDecodingError.CannotConvert(Nil, "agents.providers.codex.vacuum-seconds is too long"))

  final case class Sqlite3(output: Run.Output, grace: Run.Grace) derives ConfigReader
  final case class Tools(@configKey("sqlite3") sqlite3: Sqlite3) derives ConfigReader
  final case class PluginHost(tools: Tools) derives ConfigReader
  final case class Providers(codex: CodexRetentionConfig) derives ConfigReader
  final case class Agents(providers: Providers) derives ConfigReader
  final case class Block(agents: Agents, pluginHost: PluginHost) derives ConfigReader
  final case class Root(histmersion: Block) derives ConfigReader

  def settings(root: Config): Either[ConfigDecodingError, CodexRetention] =
    for
      read <- ConfigReader[Root].from(root.root)
      codex = read.histmersion.agents.providers.codex
      sqlite3 = read.histmersion.pluginHost.tools.sqlite3
      time <- Seconds.time(codex.vacuumSeconds)
    yield CodexRetention(
      keep = codex.keepSessionsDays,
      vacuum = if codex.vacuum then CodexRetention.Vacuum.On else CodexRetention.Vacuum.Off,
      every = codex.retentionEveryHours,
      sqlite = codex.sqlite,
      limits = Run.Limits(time, sqlite3.output, sqlite3.grace)
    )
