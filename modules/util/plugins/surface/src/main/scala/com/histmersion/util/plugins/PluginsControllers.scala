package com.histmersion
package util.plugins

import api.plugins.PluginsReport
import operations.registry.Answers
import plugin.api.Plugin
import util.runtime.Live

final class PluginsControllers(plugins: Live[PluginSet], answers: Answers):
  def list: PluginsReport =
    val set = plugins.current
    def entries[A](
        contributions: Vector[Staged.Contribution[A]],
        plugin: Plugin.Info.Id,
        kind: PluginsReport.Kind
    ): Vector[PluginsReport.Provides] =
      contributions
        .filter(_.plugin == plugin)
        .map(c => PluginsReport.Provides.contribution(kind, PluginsReport.Id.lift.rewrapped(c.id)))
    PluginsReport(
      PluginsReport.SpiVersion.lift.rewrapped(Plugin.Spi.current),
      set.plugins.map { entry =>
        val (enabled, state, errors) = entry.status match
          case PluginSet.Status.Registered =>
            (PluginsReport.Enabled(literal = true), PluginsReport.State.Registered, Vector.empty)
          case PluginSet.Status.Disabled =>
            (PluginsReport.Enabled(literal = false), PluginsReport.State.Disabled, Vector.empty)
          case PluginSet.Status.Failed(problems) =>
            (PluginsReport.Enabled(literal = true), PluginsReport.State.Failed, problems.toVector.map(answers.wire))
        val provides = entries(set.vaults, entry.info.id, PluginsReport.Kind.Vault) ++
          entries(set.fetchers, entry.info.id, PluginsReport.Kind.Fetcher) ++
          entries(set.collections, entry.info.id, PluginsReport.Kind.Collection) ++
          entries(set.catalogues, entry.info.id, PluginsReport.Kind.Catalogue) ++
          entries(set.gazetteers, entry.info.id, PluginsReport.Kind.Gazetteer) ++
          entries(set.refiners, entry.info.id, PluginsReport.Kind.Refiner) ++
          entries(set.media, entry.info.id, PluginsReport.Kind.Media)
        PluginsReport.Entry(
          PluginsReport.Id.lift.rewrapped(entry.info.id),
          PluginsReport.Version.lift.rewrapped(entry.info.version),
          PluginsReport.SpiVersion.lift.rewrapped(entry.info.spi),
          enabled,
          state,
          provides,
          errors
        )
      },
      set.notes.map(answers.wire)
    )
