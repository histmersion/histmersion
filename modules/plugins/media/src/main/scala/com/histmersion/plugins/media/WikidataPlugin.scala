package com.histmersion
package plugins.media
import com.histmersion.util.problem.{Problem, Problems}

import com.histmersion.plugin.Plugin
import com.histmersion.plugin.Registry
final class WikidataPlugin extends MediaPlugin("media-wikidata"):
  type Config = MediaPlugin.Config
  def register(c: MediaPlugin.Config, ctx: Plugin.Context): Either[Problems, Unit] =
    ctx.mediaCollections
      .add(Registry.AddId("wikidata"), WikidataPictures(c.media, ctx.licences))
