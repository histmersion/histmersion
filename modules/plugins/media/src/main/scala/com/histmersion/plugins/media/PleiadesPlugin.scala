package com.histmersion
package plugins.media
import com.histmersion.util.problem.{Problem, Problems}

import com.histmersion.plugin.Plugin
import com.histmersion.plugin.Registry
final class PleiadesPlugin extends MediaPlugin("media-pleiades"):
  type Config = MediaPlugin.Config
  def register(c: MediaPlugin.Config, ctx: Plugin.Context): Either[Problems, Unit] =
    ctx.mediaCollections
      .add(Registry.AddId("pleiades"), PleiadesPictures(c.media, ctx.licences))
