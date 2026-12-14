package com.histmersion
package plugins.media

import plugin.api.{LicenceReader, MediaCollection, Registry, Settings}

final class OpenContextPlugin extends CollectionPlugin(Registry.Id("opencontext"), Settings.Text("open-context")):
  protected def collection(settings: MediaSettings, licences: LicenceReader): MediaCollection =
    OpenContextCollection(settings, licences)
