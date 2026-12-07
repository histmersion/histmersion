package com.histmersion.domain.catalogue.places.stored

import com.histmersion.domain.catalogue.places.Place
import com.histmersion.domain.kernel.time.Year

final case class HitRow(
    id: Place.Id,
    label: Place.Label,
    kind: Place.Kind,
    periodStart: Option[Year],
    periodEnd: Option[Year],
    source: Option[Place.Source],
    names: String,
    matched: Option[String],
    findings: Int,
    contested: Boolean,
    dating: String,
    importSource: Option[Place.ImportSource]
):
  def summary: SummaryRow =
    SummaryRow(
      id = id,
      label = label,
      kind = kind,
      periodStart = periodStart,
      periodEnd = periodEnd,
      source = source,
      names = names,
      contested = contested,
      dating = dating,
      importSource = importSource
    )

object HitRow:
  type Tuple = (
      (Place.Id, Place.Label, Place.Kind, Option[Year]),
      (Option[Year], Option[Place.Source], String, Option[String]),
      (Int, Boolean, String, Option[Place.ImportSource])
  )
  def fromTuple(tuple: Tuple): HitRow =
    HitRow(
      id = tuple._1._1,
      label = tuple._1._2,
      kind = tuple._1._3,
      periodStart = tuple._1._4,
      periodEnd = tuple._2._1,
      source = tuple._2._2,
      names = tuple._2._3,
      matched = tuple._2._4,
      findings = tuple._3._1,
      contested = tuple._3._2,
      dating = tuple._3._3,
      importSource = tuple._3._4
    )
