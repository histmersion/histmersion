package com.histmersion.domain.catalogue.places.stored

import com.augustnagro.magnum.DbCodec
import com.histmersion.domain.catalogue.places.Place
import com.histmersion.kernel.boundary.db.NewtypeDb.given

final case class TreeRow(
    id: Place.Id,
    label: Place.Label,
    kind: Place.Kind,
    depth: Int,
    findings: Int,
    contested: Boolean
) derives DbCodec
