package com.histmersion
package api.research

import com.histmersion.util.json.JsonCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import com.histmersion.api.given
import com.histmersion.api.json.NewtypeCodecs.given
import com.histmersion.api.library.Citekey
import io.github.iltotore.iron.constraint.any.Pure

final case class CritiqueRef(src: Citekey, dst: Citekey) derives JsonCodec, KindlingsSchema, api.json.Schema

object CritiqueRef:
  type Wire = Wire.T
  object Wire extends Newtype[String, Pure]
