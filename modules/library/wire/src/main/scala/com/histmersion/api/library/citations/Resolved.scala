package com.histmersion.api.library.citations

import com.histmersion.api.kernel.WireConfig.given
import com.histmersion.kernel.Newtype
import com.histmersion.kernel.boundary.json.NewtypeJson.given
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

final case class Resolved(resolved: Resolved.Count) derives KindlingsJsonValueCodec, KindlingsSchema

object Resolved:
  type Count = Count.T
  object Count extends Newtype[Int, Pure]
