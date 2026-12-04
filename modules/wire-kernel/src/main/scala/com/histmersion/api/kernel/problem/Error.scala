package com.histmersion.api.kernel.problem

import com.histmersion.api.kernel.WireConfig.given
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema

final case class Error(outcome: Outcome, problems: Vector[Problem]) derives KindlingsJsonValueCodec, KindlingsSchema
