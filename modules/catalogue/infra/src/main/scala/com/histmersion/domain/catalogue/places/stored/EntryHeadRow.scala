package com.histmersion.domain.catalogue.places.stored

import com.histmersion.domain.catalogue.places.Place
import com.histmersion.domain.kernel.time.Year

final case class EntryHeadRow(
    id: Place.Id,
    label: Place.Label,
    kind: Place.Kind,
    periodStart: Option[Year],
    periodEnd: Option[Year],
    source: Option[Place.Source],
    names: String,
    contested: Boolean,
    dating: String,
    importSource: Option[Place.ImportSource],
    geometry: Option[String],
    findings: Int,
    hasBoundary: Boolean,
    timeBasis: String,
    locationPrecision: Option[String],
    creator: Option[String],
    createdAt: Option[String]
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

object EntryHeadRow:
  type Tuple = (
      ((Place.Id, Place.Label, Place.Kind), (Option[Year], Option[Year])),
      (Option[Place.Source], String, Boolean, String),
      (Option[Place.ImportSource], Option[String], Int, Boolean),
      (String, Option[String], Option[String], Option[String])
  )
  def fromTuple(tuple: Tuple): EntryHeadRow =
    EntryHeadRow(
      id = tuple._1._1._1,
      label = tuple._1._1._2,
      kind = tuple._1._1._3,
      periodStart = tuple._1._2._1,
      periodEnd = tuple._1._2._2,
      source = tuple._2._1,
      names = tuple._2._2,
      contested = tuple._2._3,
      dating = tuple._2._4,
      importSource = tuple._3._1,
      geometry = tuple._3._2,
      findings = tuple._3._3,
      hasBoundary = tuple._3._4,
      timeBasis = tuple._4._1,
      locationPrecision = tuple._4._2,
      creator = tuple._4._3,
      createdAt = tuple._4._4
    )
