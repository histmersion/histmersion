package com.histmersion.domain.catalogue.places.stored

import com.augustnagro.magnum.DbCodec
import com.histmersion.domain.catalogue.places.Place
import com.histmersion.kernel.boundary.db.NewtypeDb.given

final case class LinkRow(
    placeId: Place.Id,
    scheme: String,
    externalId: String,
    relation: String
) derives DbCodec
