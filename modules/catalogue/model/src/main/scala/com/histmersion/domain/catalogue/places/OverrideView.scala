package com.histmersion.domain.catalogue.places

import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure

final case class OverrideView(
    placeId: Place.Id,
    label: Place.Label,
    kind: Option[Place.Kind],
    period: Option[Place.Period],
    periodSet: OverrideView.PeriodSet,
    reason: Option[Place.Override.Reason],
    sourceKind: Place.Kind,
    sourcePeriod: Place.Period,
    lat: Option[Place.Lat],
    lon: Option[Place.Lon],
    sourceLat: Option[Place.Lat],
    sourceLon: Option[Place.Lon],
    updatedAt: OverrideView.UpdatedAt
)

object OverrideView:
  type PeriodSet = PeriodSet.T
  object PeriodSet extends Newtype[Boolean, Pure]:
    private[places] def lifted(raw: Boolean): PeriodSet = carry(raw)
    private[places] def rawOf(value: PeriodSet.T): Boolean = unwrap(value)

  type UpdatedAt = UpdatedAt.T
  object UpdatedAt extends Newtype[String, Pure]:
    private[places] def lifted(raw: String): UpdatedAt = carry(raw)
    private[places] def rawOf(value: UpdatedAt.T): String = unwrap(value)
