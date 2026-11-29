package com.histmersion
package util.plugins
import com.histmersion.util.problem.Problem

import com.histmersion.plugin.Plugin
import com.histmersion.pluginhost.PluginHost
import hearth.kindlings.sconfigderivation.ConfigReader
import com.histmersion.lint.{tolerated, LintRule}

final class HostProvided[C](
    id: Plugin.Info.Id,
    contribute: (C, Plugin.Context) => Either[Problem, Unit]
)(using ConfigReader[C])
    extends Plugin:
  type Config = C
  val info: Plugin.Info = Plugin.Info(id, HostProvided.Release, PluginHost.SpiGeneration)
  def register(config: C, ctx: Plugin.Context): Either[Problem, Unit] = contribute(config, ctx)

object HostProvided:
  val Ids: List[util.plugins.Plugin.Id] =
    List(
      util.plugins.Plugin.Id("ai-claude-code"),
      util.plugins.Plugin.Id("ai-codex"),
      util.plugins.Plugin.Id("ai-opencode")
    )

  val Release: Plugin.Info.Version = Plugin.Info.Version("0.1.0")

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def apply(
      id: util.plugins.Plugin.Id,
      contribute: Plugin.Context => Either[Problem, Unit]
  ): HostProvided[NoSettings] =
    new HostProvided[NoSettings](Plugin.Info.Id(id.value), (_, ctx) => contribute(ctx))

  final case class NoSettings() derives ConfigReader
