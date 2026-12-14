package com.histmersion
package plugins.media

import plugin.api.{LicenceReader, MediaCollection, Registry, Settings}

final class LocPlugin extends CollectionPlugin(Registry.Id("loc"), Settings.Text("loc")):
  protected def collection(settings: MediaSettings, licences: LicenceReader): MediaCollection =
    val _ = licences
    LocCollection(settings)
