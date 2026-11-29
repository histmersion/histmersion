package com.histmersion
package plugins.ai
import com.histmersion.util.problem.{Problem, Problems}

import com.histmersion.plugin.{AiProvider, Plugin, Spi}
import com.histmersion.plugin.Registry
import com.histmersion.lint.{tolerated, LintRule}

trait AiHttpPlugin(id: String, name: String) extends Plugin:
  type Config = HostAi
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  val info: Plugin.Info =
    Plugin.Info(Plugin.Info.Id(id), Plugin.Info.Version(AiHttpPlugin.Version), Plugin.Info.SpiVersion(Spi.Version))

  def settings(providers: HostProviders): Option[ProviderSettings]

  def provider(settings: ProviderSettings): AiProvider

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def register(c: HostAi, ctx: Plugin.Context): Either[Problems, Unit] =
    settings(c.agents.providers)
      .toRight(
        Problem.Config.Setting(Problem.SettingKey(s"histmersion.agents.providers.$name"), Problem.Config.Fault.Empty)
      )
      .flatMap(s => ctx.aiProviders.add(Registry.AddId(name), provider(s)))

object AiHttpPlugin:
  val Version = "0.1.0"
