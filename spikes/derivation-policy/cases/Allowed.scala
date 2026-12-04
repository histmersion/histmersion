package com.histmersion.api.library

import hearth.kindlings.jsoniterderivation.{JsoniterConfig, KindlingsJsonValueCodec}
import hearth.kindlings.tapirschemaderivation.KindlingsSchema

given JsoniterConfig = JsoniterConfig.default

final case class SourceView(citekey: String, title: String) derives KindlingsJsonValueCodec, KindlingsSchema
