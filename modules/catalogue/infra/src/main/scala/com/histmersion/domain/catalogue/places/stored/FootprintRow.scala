package com.histmersion.domain.catalogue.places.stored

import com.augustnagro.magnum.DbCodec
import com.histmersion.domain.catalogue.places.Place
import com.histmersion.domain.kernel.time.Year
import com.histmersion.kernel.boundary.db.NewtypeDb.given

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
) derives DbCodec
