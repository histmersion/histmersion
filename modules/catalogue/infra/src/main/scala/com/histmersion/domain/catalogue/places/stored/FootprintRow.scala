package com.histmersion.domain.catalogue.places.stored

import com.histmersion.domain.catalogue.places.Place
import com.histmersion.domain.kernel.time.Year

final case class FootprintRow(
    id: Int,
    placeId: Place.Id,
    role: String,
    periodStart: Option[Year],
    periodEnd: Option[Year],
    certainty: Option[String],
    accuracyM: Option[Double],
    citekey: Option[String],
    geometry: Option[String]
)

object FootprintRow:
  type Tuple = (
      (Int, Place.Id, String),
      (Option[Year], Option[Year], Option[String]),
      (Option[Double], Option[String], Option[String])
  )
  def fromTuple(tuple: Tuple): FootprintRow =
    FootprintRow(
      id = tuple._1._1,
      placeId = tuple._1._2,
      role = tuple._1._3,
      periodStart = tuple._2._1,
      periodEnd = tuple._2._2,
      certainty = tuple._2._3,
      accuracyM = tuple._3._1,
      citekey = tuple._3._2,
      geometry = tuple._3._3
    )
