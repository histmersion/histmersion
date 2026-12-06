package com.histmersion.domain.catalogue.places.stored

import com.augustnagro.magnum.DbCodec
import com.histmersion.domain.catalogue.places.Place
import com.histmersion.kernel.boundary.db.NewtypeDb.given

final case class ManualNameRow(
    placeId: Place.Id,
    label: Place.Label,
    name: String,
    lang: String
) derives DbCodec
