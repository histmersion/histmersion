package com.histmersion.util.plugins

import com.histmersion.api.plugins.PluginsReport
import com.histmersion.operations.registry.Answers
import com.histmersion.plugin.api.Plugin
import com.histmersion.util.runtime.Live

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
            (PluginsReport.Enabled(literal = true), PluginsReport.State.registered, Vector.empty)
          case PluginSet.Status.Disabled =>
            (PluginsReport.Enabled(literal = false), PluginsReport.State.disabled, Vector.empty)
          case PluginSet.Status.Failed(problems) =>
            (PluginsReport.Enabled(literal = true), PluginsReport.State.failed, problems.toVector.map(answers.wire))
        val provides = entries(set.vaults, entry.info.id, PluginsReport.Kind.Vault) ++
          entries(set.fetchers, entry.info.id, PluginsReport.Kind.Fetcher) ++
          entries(set.collections, entry.info.id, PluginsReport.Kind.Collection) ++
          entries(set.catalogues, entry.info.id, PluginsReport.Kind.Catalogue) ++
          entries(set.gazetteers, entry.info.id, PluginsReport.Kind.Gazetteer)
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
