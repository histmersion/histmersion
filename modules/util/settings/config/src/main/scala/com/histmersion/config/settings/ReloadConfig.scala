package com.histmersion.config.settings

import com.histmersion.kernel.boundary.config.NewtypeConfig.given
import com.histmersion.util.settings.Reload
import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader}
import org.ekrich.config.Config

final case class ReloadConfig(watch: Boolean, watchDebounceMs: Reload.Debounce, drainSeconds: Reload.Drain)
    derives ConfigReader:
  def reload: Reload =
    Reload(
      watching = if watch then Reload.Watching.On(watchDebounceMs) else Reload.Watching.Off,
      drain = drainSeconds
    )

object ReloadConfig:
  final case class Block(config: ReloadConfig) derives ConfigReader

  final case class Root(histmersion: Block) derives ConfigReader

  def settings(root: Config): Either[ConfigDecodingError, Reload] =
    ConfigReader[Root].from(root.root).map(_.histmersion.config.reload)
