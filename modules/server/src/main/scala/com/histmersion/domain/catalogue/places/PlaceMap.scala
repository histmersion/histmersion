package com.histmersion
package domain.catalogue.places

import com.histmersion.api.catalogue.GeoTime
import com.histmersion.domain.DeepTime
import com.histmersion.util.database.Transactor
import com.histmersion.domain.catalogue.Place
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.Layer, "pending G7 (separate types per layer)")
trait PlaceMap:
  def shapes(
      kind: Option[Place.Kind.Wire],
      time: GeoTime,
      limit: PageSize,
      modernFrom: DeepTime.SignedYear
  ): PlaceDetailRow.Geometry

object PlaceMap:
  def apply(db: Transactor): PlaceMap = Implementation(db)

  final private class Implementation(db: Transactor) extends PlaceMap:
    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    def shapes(
        kind: Option[Place.Kind.Wire],
        time: GeoTime,
        limit: PageSize,
        modernFrom: DeepTime.SignedYear
    ): PlaceDetailRow.Geometry =
      PlaceDetailRow.Geometry(db.read(PlaceRepo.geoJsonAt(kind, time, PlaceRepo.Limit(limit.value), modernFrom)).value)
