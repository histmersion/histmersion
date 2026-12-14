package com.histmersion
package plugins.media

import plugin.api.{Plugin, Registry, Settings}

import scala.language.experimental.captureChecking

final class WikidataMediaPlugin extends Plugin:
  def info: Plugin.Info =
    Plugin.Info(Plugin.Info.Id("media-wikidata"), Plugin.Info.Version("0.1.0"), Plugin.Spi.current)
  def register(settings: Settings, context: Plugin.Context^): Either[Plugin.Failure, Unit] =
    WikidataSettings
      .read(settings)
      .flatMap(conf =>
        context.mediaCollections.add(Registry.Id("wikidata"), WikidataPictures(conf, Commons(conf, context.licences)))
      )
