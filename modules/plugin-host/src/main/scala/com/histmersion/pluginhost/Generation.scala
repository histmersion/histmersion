package com.histmersion
package pluginhost

import com.histmersion.api.plugins.{PluginsReport, PluginStatus}
import com.histmersion.plugin.*
import org.ekrich.config.Config

import scala.jdk.CollectionConverters.*
import scala.util.Try
import com.histmersion.lint.{tolerated, LintRule}

final case class Generation(
    registries: Registries,
    report: PluginsReport,
    contributions: Map[Plugin.Info.Id, Registries] = Map.empty,
    rebuilt: List[Plugin.Info.Id] = Nil,
    withSecrets: Set[Plugin.Info.Id] = Set.empty,
    blocks: Map[Plugin.Info.Id, Config] = Map.empty,
    secretValues: Map[Plugin.Info.Id, Map[Secret.Ref, PluginHost.SecretValue]] = Map.empty
):
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def carry(id: Plugin.Info.Id): Option[(PluginStatus, Registries)] =
    report.plugins.find(_.id.value == id.value).map(st => st -> contributions.getOrElse(id, Registries.empty))

  def registered: Set[Plugin.Info.Id] = contributions.keySet

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def secret(pluginId: Plugin.Info.Id, key: PluginHost.ConfigPath): Option[PluginHost.SecretValue] =
    for
      block <- blocks.get(pluginId)
      text <- Try(block.getString(key.value)).toOption
      ref <- Secret.Ref.parse(Secret.ParseText(text)).toOption
      value <- secretValues.get(pluginId).flatMap(_.get(ref))
    yield value

object Generation:
  val empty: Generation = Generation(Registries.empty, PluginsReport(PluginsReport.SpiVersion.generation(Spi.Version)))
