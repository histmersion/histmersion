package com.histmersion.api.kernel.problem

import com.histmersion.api.kernel.WireConfig.given
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema

enum Outcome derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
  case Usage, Refused, Unreachable, NotFound, Conflict, Unavailable, Fault, Unknown
