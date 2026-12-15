package com.histmersion
package api.settings

import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

final case class Change(key: Field.Key, value: Option[Change.Value]) derives KindlingsJsonValueCodec, KindlingsSchema

object Change:
  type Value = Value.T
  object Value extends Newtype[String, Pure]
