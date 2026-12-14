package com.histmersion
package plugins.media

import plugin.api.{LicenceReader, MediaCollection, Registry, Settings}

final class AicPlugin extends CollectionPlugin(Registry.Id("aic"), Settings.Text("aic")):
  protected def collection(settings: MediaSettings, licences: LicenceReader): MediaCollection =
    val _ = licences
    ArtInstituteCollection(settings)
