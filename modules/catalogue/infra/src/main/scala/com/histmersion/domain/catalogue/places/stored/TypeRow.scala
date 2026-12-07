package com.histmersion.domain.catalogue.places.stored

import com.histmersion.domain.catalogue.places.Place
import com.histmersion.domain.kernel.time.Year

final case class TypeRow(
    placeId: Place.Id,
    typeLabel: String,
    periodStart: Option[Year],
    periodEnd: Option[Year],
    citekey: Option[String]
)

object TypeRow:
  type Tuple = ((Place.Id, String, Option[Year]), (Option[Year], Option[String]))
  def fromTuple(tuple: Tuple): TypeRow =
    TypeRow(
      placeId = tuple._1._1,
      typeLabel = tuple._1._2,
      periodStart = tuple._1._3,
      periodEnd = tuple._2._1,
      citekey = tuple._2._2
    )
