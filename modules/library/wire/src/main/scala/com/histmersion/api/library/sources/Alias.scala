package com.histmersion.api.library.sources

import com.histmersion.api.kernel.WireConfig.given
import com.histmersion.api.library.Citekey
import com.histmersion.kernel.boundary.json.NewtypeJson.given
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema

final case class Alias(alias: Citekey, citekey: Citekey) derives KindlingsJsonValueCodec, KindlingsSchema
