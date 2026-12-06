package com.histmersion.domain.catalogue.places.stored

import com.augustnagro.magnum.DbCodec
import com.histmersion.domain.catalogue.places.Place
import com.histmersion.domain.kernel.time.Year
import com.histmersion.kernel.boundary.db.NewtypeDb.given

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
) derives DbCodec:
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
