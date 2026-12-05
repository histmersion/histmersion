package com.histmersion.api.kernel.problem

import com.histmersion.api.kernel.WireConfig.given
import com.histmersion.util.nonempty.NonEmptyVector
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema

final case class Error(outcome: Outcome, problems: NonEmptyVector[Problem])
    derives KindlingsJsonValueCodec,
      KindlingsSchema
