package com.histmersion
package api.research

import com.histmersion.util.json.JsonCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import com.histmersion.api.given
import com.histmersion.api.json.NewtypeCodecs.given
import io.github.iltotore.iron.constraint.any.Pure

final case class CritiquePair(
    src: CritiqueSide,
    kinds: List[CritiquePair.Kinds],
    dst: CritiqueSide,
    state: CritiqueState,
    reason: Option[Coverage.Rationale] = None,
    reasonBy: Option[CritiquePair.ReasonBy] = None
) derives JsonCodec,
      KindlingsSchema,
      api.json.Schema

object CritiquePair:

  type Kinds = Kinds.T
  object Kinds extends Newtype[String, Pure]
  export api.automation.Activity.Actor as ReasonBy
