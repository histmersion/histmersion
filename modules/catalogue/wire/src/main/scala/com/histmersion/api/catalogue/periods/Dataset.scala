package com.histmersion
package api.catalogue.periods

import kernel.boundary.json.WireConfig.given

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.jsoniterderivation.annotations.named
import hearth.kindlings.tapirschemaderivation.KindlingsSchema

enum Dataset derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
  @named("seed") case Seed
  @named("local") case Local
