package com.histmersion
package util.settings

import com.histmersion.config.{AppConfig, LoadedConfig, UserConfigFile}
import ox.{forkDiscard, useInScope}

import scala.concurrent.duration.*
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.G9PrefixRole, "pending G9 (namespaces, not prefixes)")
final case class HotConfig(app: AppConfig, loaded: LoadedConfig)

object HotConfig:
  def fixed(cfg: AppConfig): HotConfig =
    HotConfig(cfg, LoadedConfig(cfg, UserConfigFile(None, loaded = UserConfigFile.Loaded(false))))
