package com.histmersion.api.settings

import com.histmersion.api.kernel.WireConfig.given
import com.histmersion.kernel.Newtype
import com.histmersion.kernel.boundary.json.NewtypeJson.given
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

final case class Change(key: Field.Key, value: Option[Change.Value]) derives KindlingsJsonValueCodec, KindlingsSchema

object Change:
  type Value = Value.T
  object Value extends Newtype[String, Pure]
