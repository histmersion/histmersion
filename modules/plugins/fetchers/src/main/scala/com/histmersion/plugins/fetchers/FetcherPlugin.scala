package com.histmersion
package plugins.fetchers

import com.histmersion.plugin.{Plugin, Spi}
import com.histmersion.lint.{tolerated, LintRule}

trait FetcherPlugin(id: String) extends Plugin:
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  val info: Plugin.Info =
    Plugin.Info(Plugin.Info.Id(id), Plugin.Info.Version(FetcherPlugin.Version), Plugin.Info.SpiVersion(Spi.Version))

object FetcherPlugin:
  val Version = "0.1.0"
