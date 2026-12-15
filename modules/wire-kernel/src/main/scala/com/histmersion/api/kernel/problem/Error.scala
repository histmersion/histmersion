package com.histmersion
package api.kernel.problem

import kernel.boundary.json.WireConfig.given
import util.nonempty.NonEmptyVector

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema

final case class Error(outcome: Outcome, problems: NonEmptyVector[Problem])
    derives KindlingsJsonValueCodec,
      KindlingsSchema
