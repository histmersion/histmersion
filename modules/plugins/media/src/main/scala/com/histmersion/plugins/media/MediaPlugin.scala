package com.histmersion
package plugins.media

import com.histmersion.plugin.{Plugin, Spi}
import com.histmersion.util.problem.{External, Problem}
import hearth.kindlings.sconfigderivation.ConfigReader
import com.histmersion.lint.{tolerated, LintRule}

trait MediaPlugin(id: String) extends Plugin:
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  val info: Plugin.Info =
    Plugin.Info(Plugin.Info.Id(id), Plugin.Info.Version(MediaPlugin.Version), Plugin.Info.SpiVersion(Spi.Version))

object MediaPlugin:
  val Version = "0.1.0"

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def said(plugin: String, claim: Problem.Plugin.Claim, text: String): Problem =
    Problem.Plugin.Said(Problem.Plugin.Id(plugin), claim, External.PluginSaid.of(text))

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def rejected(plugin: String, item: String, refusal: Problem.Plugin.Refusal): Problem =
    Problem.Plugin.Rejected(Problem.Plugin.Id(plugin), Problem.Raw(item), refusal)

  def notOpen[A](field: Problem.Field, stated: Option[A]): Problem.Plugin.Refusal =
    Problem.Plugin.Refusal.NotOpen(field, stated.toVector.map(v => Problem.Raw(s"$v")))

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def missing(field: String, at: String*): Problem =
    Problem.Invalid.Missing(Problem.Field(field), at.toVector.map(Problem.Field(_)))

  final case class Config(media: MediaSettings) derives ConfigReader
