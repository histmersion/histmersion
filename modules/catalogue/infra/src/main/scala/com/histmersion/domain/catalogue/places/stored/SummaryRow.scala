package com.histmersion.domain.catalogue.places.stored

import com.histmersion.domain.catalogue.places.Place
import com.histmersion.domain.kernel.time.Year

final case class SummaryRow(
    id: Place.Id,
    label: Place.Label,
    kind: Place.Kind,
    periodStart: Option[Year],
    periodEnd: Option[Year],
    source: Option[Place.Source],
    names: String,
    contested: Boolean,
    dating: String,
    importSource: Option[Place.ImportSource]
)

object SummaryRow:
  type Tuple = (
      (Place.Id, Place.Label, Place.Kind, Option[Year]),
      (Option[Year], Option[Place.Source], String),
      (Boolean, String, Option[Place.ImportSource])
  )
  def fromTuple(tuple: Tuple): SummaryRow =
    SummaryRow(
      id = tuple._1._1,
      label = tuple._1._2,
      kind = tuple._1._3,
      periodStart = tuple._1._4,
      periodEnd = tuple._2._1,
      source = tuple._2._2,
      names = tuple._2._3,
      contested = tuple._3._1,
      dating = tuple._3._2,
      importSource = tuple._3._3
    )
