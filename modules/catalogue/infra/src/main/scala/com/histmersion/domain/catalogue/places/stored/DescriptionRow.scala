package com.histmersion.domain.catalogue.places.stored

import com.augustnagro.magnum.DbCodec

final case class DescriptionRow(
    text: String,
    lang: String,
    importSource: String,
    importRef: String,
    importVersion: Option[String]
) derives DbCodec
