package com.histmersion
package api.library.agents

import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.Strict.given

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure
import sttp.tapir.Schema.annotations.{description, encodedName}

object AcquisitionAnswer:
  type Text = Text.T
  object Text extends Newtype[String, Pure]

  @encodedName("Pick")
  final case class Pick(
      @description("The DOI of a candidate, exactly as listed") doi: Text,
      @description("Why it belongs to the goal, in one sentence") why: Text
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("Ranking")
  final case class Ranking(
      @description("The candidates that belong to the goal, most important first; leave out the rest") picks: Vector[
        Pick
      ]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema
