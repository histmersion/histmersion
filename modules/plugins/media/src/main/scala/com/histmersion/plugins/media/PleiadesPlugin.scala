package com.histmersion
package plugins.media

import plugin.api.{Plugin, Registry, Settings}

import scala.language.experimental.captureChecking

final class PleiadesPlugin extends Plugin:
  def info: Plugin.Info =
    Plugin.Info(Plugin.Info.Id("media-pleiades"), Plugin.Info.Version("0.1.0"), Plugin.Spi.current)
  def register(settings: Settings, context: Plugin.Context^): Either[Plugin.Failure, Unit] =
    for
      collection <- MediaSettings.read(settings, Settings.Text("pleiades"))
      common <- WikidataSettings.read(settings)
      _ <- context.mediaCollections.add(
        Registry.Id("pleiades"),
        PleiadesPictures(collection, Commons(common, context.licences))
      )
    yield ()
