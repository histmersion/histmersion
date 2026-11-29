package com.histmersion
package plugins.events
import com.histmersion.util.problem.{Problem, Problems}

import com.histmersion.plugin.Plugin
import com.histmersion.plugin.Registry
final class GvpPlugin extends EventsPlugin("events-gvp"):
  type Config = GvpConfig
  def register(c: GvpConfig, ctx: Plugin.Context): Either[Problems, Unit] =
    ctx.eventCatalogues
      .add(Registry.AddId("gvp"), GvpCatalogue(c.events))
