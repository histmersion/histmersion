package com.histmersion
package api.kernel.problem

import kernel.boundary.json.WireConfig.given

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema

enum Outcome derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
  case Usage, Refused, Unreachable, NotFound, Conflict, Unavailable, Fault, Unknown
