package com.histmersion
package plugins.media

import plugin.api.{LicenceReader, MediaCollection, Registry, Settings}

final class SmithsonianPlugin extends CollectionPlugin(Registry.Id("smithsonian"), Settings.Text("smithsonian")):
  protected def collection(settings: MediaSettings, licences: LicenceReader): MediaCollection =
    val _ = licences
    SmithsonianCollection(settings)
