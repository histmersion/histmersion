package com.histmersion
package plugins.media

import com.histmersion.plugin.MediaCollection
import com.histmersion.plugin.Plugin.Config.given
import hearth.kindlings.sconfigderivation.ConfigReader
import io.github.iltotore.iron.constraint.any.Pure

final case class MediaSettings(
    requestIntervalMs: MediaCollection.RequestIntervalMs,
    displayPx: MediaSettings.DisplayPx,
    thumbPx: MediaSettings.ThumbPx,
    perProperty: MediaSettings.PerProperty,
    wikidata: WikidataSettings,
    commons: Commons.Settings,
    depicts: DepictsSettings,
    met: CollectionSettings,
    cleveland: CollectionSettings,
    aic: CollectionSettings,
    loc: CollectionSettings,
    pleiades: CollectionSettings,
    openContext: CollectionSettings,
    smithsonian: CollectionSettings,
    europeana: CollectionSettings
) derives ConfigReader

object MediaSettings:
  type DisplayPx = DisplayPx.T
  object DisplayPx extends Newtype[Int, Pure]
  type ThumbPx = ThumbPx.T
  object ThumbPx extends Newtype[Int, Pure]
  type PerProperty = PerProperty.T
  object PerProperty extends Newtype[Int, Pure]
