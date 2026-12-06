package com.histmersion.domain.catalogue.places.stored

import com.augustnagro.magnum.DbCodec

final case class RegisterRow(
    key: String,
    value: String
) derives DbCodec
