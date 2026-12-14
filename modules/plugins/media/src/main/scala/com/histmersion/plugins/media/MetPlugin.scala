package com.histmersion
package plugins.media

import plugin.api.{LicenceReader, MediaCollection, Registry, Settings}

final class MetPlugin extends CollectionPlugin(Registry.Id("met"), Settings.Text("met")):
  protected def collection(settings: MediaSettings, licences: LicenceReader): MediaCollection =
    val _ = licences
    MetCollection(settings)
