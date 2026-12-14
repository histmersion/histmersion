package com.histmersion
package plugins.media

import plugin.api.MediaItem

import io.scalaland.chimney.dsl.*

import scala.language.experimental.safe

final class SafeMediaTransform:
  def thumbnail(item: MediaItem, url: Option[MediaItem.ThumbUrl]): MediaItem =
    item.into[MediaItem].withFieldConst(_.thumbUrl, url).transform
