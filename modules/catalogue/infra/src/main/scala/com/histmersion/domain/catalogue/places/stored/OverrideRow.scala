package com.histmersion.domain.catalogue.places.stored

import com.histmersion.domain.catalogue.places.Place
import com.histmersion.domain.kernel.time.Year

final case class OverrideRow(
    placeId: Place.Id,
    label: Place.Label,
    kind: Option[String],
    periodStart: Option[Year],
    periodEnd: Option[Year],
    periodSet: Boolean,
    reason: Option[String],
    sourceKind: String,
    sourcePeriodStart: Option[Year],
    sourcePeriodEnd: Option[Year],
    updatedAt: String,
    lat: Option[Double],
    lon: Option[Double],
    sourceLat: Option[Double],
    sourceLon: Option[Double]
)

object OverrideRow:
  type Tuple = (
      (Place.Id, Place.Label, Option[String], Option[Year]),
      (Option[Year], Boolean, Option[String], String),
      (Option[Year], Option[Year], String, Option[Double]),
      (Option[Double], Option[Double], Option[Double])
  )
  def fromTuple(tuple: Tuple): OverrideRow =
    OverrideRow(
      placeId = tuple._1._1,
      label = tuple._1._2,
      kind = tuple._1._3,
      periodStart = tuple._1._4,
      periodEnd = tuple._2._1,
      periodSet = tuple._2._2,
      reason = tuple._2._3,
      sourceKind = tuple._2._4,
      sourcePeriodStart = tuple._3._1,
      sourcePeriodEnd = tuple._3._2,
      updatedAt = tuple._3._3,
      lat = tuple._3._4,
      lon = tuple._4._1,
      sourceLat = tuple._4._2,
      sourceLon = tuple._4._3
    )
