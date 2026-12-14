package com.histmersion
package plugins.media

import plugin.api.{LicenceReader, MediaCollection, Registry, Settings}

final class EuropeanaPlugin extends CollectionPlugin(Registry.Id("europeana"), Settings.Text("europeana")):
  protected def collection(settings: MediaSettings, licences: LicenceReader): MediaCollection =
    EuropeanaCollection(settings, licences)
