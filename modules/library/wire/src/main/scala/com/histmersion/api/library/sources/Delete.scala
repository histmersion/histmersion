package com.histmersion
package api.library.sources

import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.Strict.given

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

final case class Delete(apply: Option[Delete.Apply]) derives KindlingsJsonValueCodec, KindlingsSchema

object Delete:
  type Apply = Apply.T
  object Apply extends Newtype[Boolean, Pure]
