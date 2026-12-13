package com.histmersion
package domain.media

import domain.kernel.entity.Id
import domain.media.assets.{Asset, DisplayedPicture}

final case class MediaState(assets: Map[Id[Asset], Asset], pictures: Vector[DisplayedPicture])

object MediaState:
  def empty: MediaState = MediaState(Map.empty, Vector.empty)
