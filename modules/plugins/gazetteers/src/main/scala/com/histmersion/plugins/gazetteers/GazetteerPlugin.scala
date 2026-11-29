package com.histmersion
package plugins.gazetteers
import com.histmersion.util.problem.{Problem, Problems}

import com.histmersion.plugin.{Plugin, Spi}
import com.histmersion.plugin.Registry
import com.histmersion.lint.{tolerated, LintRule}

trait GazetteerPlugin(id: String, name: String, source: DownloadedGazetteer) extends Plugin:
  type Config = GazetteerSettings
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  val info: Plugin.Info =
    Plugin.Info(Plugin.Info.Id(id), Plugin.Info.Version(GazetteerPlugin.Version), Plugin.Info.SpiVersion(Spi.Version))
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def register(c: GazetteerSettings, ctx: Plugin.Context): Either[Problems, Unit] =
    ctx.gazetteerSources.add(Registry.AddId(name), source)

object GazetteerPlugin:
  val Version = "0.1.0"
