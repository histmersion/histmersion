package com.histmersion
package domain.media.assets

import kernel.boundary.db.NewtypeDb.given

import com.augustnagro.magnum.{sql, Frag}

final private[assets] case class PictureFilter(
    provider: Option[MediaItem.Facet.Key],
    licence: Option[MediaItem.Facet.Key]
):
  def fragment: Frag =
    sql"""($provider::text IS NULL OR ($provider::text = 'source' AND a.provider IS NULL) OR a.provider = $provider::text)
      AND ($licence::text IS NULL OR ($licence::text = 'none' AND coalesce(btrim(a.license), '') = '')
           OR a.license = $licence::text)"""
