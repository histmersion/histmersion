package com.histmersion
package plugins.media

import plugin.api.{LicenceReader, MediaCollection, Plugin, Registry, Settings}

import scala.language.experimental.captureChecking

abstract class CollectionPlugin(id: Registry.Id, provider: Settings.Text) extends Plugin:
  def info: Plugin.Info =
    Plugin.Info(Plugin.Info.Id.of("media-" + id.plain), Plugin.Info.Version("0.1.0"), Plugin.Spi.current)
  protected def collection(settings: MediaSettings, licences: LicenceReader): MediaCollection
  def register(settings: Settings, context: Plugin.Context^): Either[Plugin.Failure, Unit] =
    MediaSettings
      .read(settings, provider)
      .flatMap(conf => context.mediaCollections.add(id, collection(conf, context.licences)))
