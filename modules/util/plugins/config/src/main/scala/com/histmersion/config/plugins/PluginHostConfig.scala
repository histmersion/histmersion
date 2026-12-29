package com.histmersion
package config.plugins

import kernel.Newtype
import kernel.boundary.config.NewtypeConfig.given
import util.process.{Run, Tool}

import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader}
import hearth.kindlings.sconfigderivation.annotations.configKey
import io.github.iltotore.iron.constraint.numeric.Positive
import org.ekrich.config.Config

import java.time.Duration

final case class PluginHostConfig(
    callSeconds: PluginHostConfig.CallSeconds,
    tools: Option[PluginHostConfig.Tools],
    runtimes: Option[PluginHostConfig.Runtimes],
    launches: Option[PluginHostConfig.Launches]
) derives ConfigReader:
  def bounds: Map[Tool, Run.Limits] = tools.fold(Map.empty[Tool, Run.Limits]) { tools =>
    Map(Tool("calibredb") -> tools.calibredb.limits, Tool("sqlite3") -> tools.sqlite3.limits)
  }

object PluginHostConfig:
  final case class Tools(calibredb: Bounds, @configKey("sqlite3") sqlite3: Bounds) derives ConfigReader

  final case class Bounds(time: Run.Time, output: Run.Output, grace: Run.Grace) derives ConfigReader:
    def limits: Run.Limits = Run.Limits(time, output, grace)

  final case class Runtimes(
      output: Run.Output,
      diagnostics: Run.Output,
      drain: Run.Grace,
      grace: Run.Grace,
      inherit: Vector[Run.Variable]
  ) derives ConfigReader

  final case class Launches(
      time: Run.Time,
      output: Run.Output,
      diagnostics: Run.Output,
      drain: Run.Grace,
      grace: Run.Grace
  ) derives ConfigReader

  type CallSeconds = CallSeconds.T
  object CallSeconds extends Newtype[Long, Positive]:
    extension (seconds: CallSeconds) def period: Duration = Duration.ofSeconds(unwrap(seconds))

  final case class Root(histmersion: Block) derives ConfigReader

  final case class Block(pluginHost: PluginHostConfig) derives ConfigReader

  def settings(root: Config): Either[ConfigDecodingError, PluginHostConfig] =
    ConfigReader[Root].from(root.root).map(_.histmersion.pluginHost)
