package com.histmersion
package domain.catalogue.maptiles

import io.github.iltotore.iron.constraint.any.Pure

final private[maptiles] case class UndatedSite(
    id: UndatedSite.Id,
    lat: Latitude,
    lon: Longitude,
    siteType: Option[UndatedSite.SiteType]
)

private[maptiles] object UndatedSite:
  type Id = Id.T
  object Id extends Newtype[String, Pure]
  type SiteType = SiteType.T
  object SiteType extends Newtype[String, Pure]
