package com.histmersion.domain.library.stored

import hearth.kindlings.jsoniterderivation.{JsoniterConfig, KindlingsJsonValueCodec}

given JsoniterConfig = JsoniterConfig.default

final case class StoredFinding(place: String, year: Long) derives KindlingsJsonValueCodec
