package com.histmersion.domain.catalogue.places.stored

import com.augustnagro.magnum.DbCodec

final case class CountsRow(
    sources: Int,
    findings: Int,
    articles: Int,
    events: Int
) derives DbCodec
