package com.histmersion
package plugins.media

import plugin.api.{LicenceReader, MediaCollection, Registry, Settings}

final class ClevelandPlugin extends CollectionPlugin(Registry.Id("cleveland"), Settings.Text("cleveland")):
  protected def collection(settings: MediaSettings, licences: LicenceReader): MediaCollection =
    val _ = licences
    ClevelandCollection(settings)
