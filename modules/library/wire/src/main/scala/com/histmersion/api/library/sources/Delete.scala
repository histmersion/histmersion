package com.histmersion.api.library.sources

import com.histmersion.api.kernel.WireConfig.Strict.given
import com.histmersion.kernel.Newtype
import com.histmersion.kernel.boundary.json.NewtypeJson.given
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

final case class Delete(apply: Option[Delete.Apply]) derives KindlingsJsonValueCodec, KindlingsSchema

object Delete:
  type Apply = Apply.T
  object Apply extends Newtype[Boolean, Pure]
