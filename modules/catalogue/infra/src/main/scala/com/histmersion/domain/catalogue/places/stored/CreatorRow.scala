package com.histmersion.domain.catalogue.places.stored

import com.augustnagro.magnum.DbCodec

final case class CreatorRow(
    creator: Option[String],
    createdAt: Option[String]
) derives DbCodec
