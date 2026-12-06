package com.histmersion.domain.catalogue.places.stored

import com.augustnagro.magnum.DbCodec
import com.histmersion.domain.catalogue.places.Place
import com.histmersion.domain.kernel.time.Year
import com.histmersion.kernel.boundary.db.NewtypeDb.given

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
) derives DbCodec
