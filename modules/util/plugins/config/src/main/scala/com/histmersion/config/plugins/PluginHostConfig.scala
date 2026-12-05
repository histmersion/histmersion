package com.histmersion.config.plugins

import com.histmersion.kernel.Newtype
import com.histmersion.kernel.boundary.config.NewtypeConfig.given
import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader}
import io.github.iltotore.iron.constraint.numeric.Positive
import java.time.Duration
import org.ekrich.config.Config

final case class PluginHostConfig(callSeconds: PluginHostConfig.CallSeconds) derives ConfigReader

object PluginHostConfig:
  type CallSeconds = CallSeconds.T
  object CallSeconds extends Newtype[Long, Positive]:
    extension (seconds: CallSeconds) def period: Duration = Duration.ofSeconds(unwrap(seconds))

  final case class Root(histmersion: Block) derives ConfigReader

  final case class Block(pluginHost: PluginHostConfig) derives ConfigReader

  def settings(root: Config): Either[ConfigDecodingError, PluginHostConfig] =
    ConfigReader[Root].from(root.root).map(_.histmersion.pluginHost)
