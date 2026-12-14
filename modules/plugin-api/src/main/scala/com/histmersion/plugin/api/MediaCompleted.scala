package com.histmersion
package plugin.api

import scala.language.experimental.safe

final case class MediaCompleted(
    items: Map[MediaItem.Key, MediaItem],
    failed: Vector[MediaFound.Failed] = Vector.empty
) derives CanEqual
