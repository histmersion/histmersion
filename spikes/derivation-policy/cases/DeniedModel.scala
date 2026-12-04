package com.histmersion.domain.library

import hearth.kindlings.jsoniterderivation.{JsoniterConfig, KindlingsJsonValueCodec}

given JsoniterConfig = JsoniterConfig.default

final case class Source(citekey: String, title: String) derives KindlingsJsonValueCodec
