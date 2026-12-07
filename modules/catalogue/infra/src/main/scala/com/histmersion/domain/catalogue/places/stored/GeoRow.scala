package com.histmersion.domain.catalogue.places.stored

import com.histmersion.domain.catalogue.places.Place
import com.histmersion.domain.kernel.time.Year

final case class GeoRow(
    id: Place.Id,
    label: Place.Label,
    kind: Place.Kind,
    periodStart: Option[Year],
    periodEnd: Option[Year],
    dating: String,
    basis: String,
    hasBoundary: Boolean,
    geojson: String,
    siteType: Option[String]
)

object GeoRow:
  type Tuple = (
      (Place.Id, Place.Label, Place.Kind, Option[Year]),
      (Option[Year], String, String),
      (Boolean, String, Option[String])
  )
  def fromTuple(tuple: Tuple): GeoRow =
    GeoRow(
      id = tuple._1._1,
      label = tuple._1._2,
      kind = tuple._1._3,
      periodStart = tuple._1._4,
      periodEnd = tuple._2._1,
      dating = tuple._2._2,
      basis = tuple._2._3,
      hasBoundary = tuple._3._1,
      geojson = tuple._3._2,
      siteType = tuple._3._3
    )
