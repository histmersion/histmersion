package com.histmersion.domain.catalogue.places.stored

import com.augustnagro.magnum.DbCodec
import com.histmersion.domain.catalogue.places.Place
import com.histmersion.domain.kernel.time.Year
import com.histmersion.kernel.boundary.db.NewtypeDb.given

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
