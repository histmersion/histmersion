package com.histmersion.domain.research

import hearth.kindlings.jsoniterderivation.{JsoniterConfig, KindlingsJsonValueCodec}
import hearth.kindlings.jsoniterderivation.policy.allowDerivationForJsoniterDerivation

given JsoniterConfig = JsoniterConfig.default

final case class Article(slug: String) derives KindlingsJsonValueCodec
